package com.tzerone.tzphotoedit.expiry

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Source
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Single source of truth for the real-time remote App Expired kill switch.
 *
 * - Read-only access to Firestore document `app_config/status`.
 * - Locks immediately on any valid cache or server result saying expired.
 * - Unlocks ONLY on a valid server result (`metadata.isFromCache == false`).
 * - Persists raw values (`enabled`, `min_version_code`) only from valid server results.
 * - Recomputes verdict against `ExpiryConfig.APP_VERSION_CODE` on every startup.
 */
object ExpiryManager {

    private val initialized = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<(Boolean) -> Unit>()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var expired: Boolean = false

    @Volatile
    private var lastLaunchedExpiredAtMs: Long = 0L

    private var currentResumedActivityRef: WeakReference<Activity>? = null
    private var snapshotListener: ListenerRegistration? = null
    private var retryIndex: Int = 0
    private var retryScheduled: Boolean = false
    private var networkCallbackRegistered: Boolean = false
    private var lifecycleObserverRegistered: Boolean = false
    private var hasSeenFirstProcessStart: Boolean = false
    private var serverFetchInFlight: Boolean = false

    private val retryAttachRunnable = Runnable {
        retryScheduled = false
        attachSnapshotListener()
    }

    private val processLifecycleObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            if (!hasSeenFirstProcessStart) {
                hasSeenFirstProcessStart = true
                return
            }
            checkServerOnce()
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            mainHandler.post {
                checkServerOnce()
            }
        }
    }

    private val activityLifecycleCallbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit

        override fun onActivityResumed(activity: Activity) {
            if (activity is ExpiredActivity) {
                currentResumedActivityRef = WeakReference(activity)
                return
            }
            currentResumedActivityRef = WeakReference(activity)
            if (expired && !activity.isFinishing && !activity.isDestroyed) {
                launchExpiredActivity(activity)
            }
        }

        override fun onActivityPaused(activity: Activity) {
            if (currentResumedActivityRef?.get() === activity) {
                currentResumedActivityRef = null
            }
        }

        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    fun init(application: Application) {
        if (!initialized.compareAndSet(false, true)) return
        val ctx = application.applicationContext
        appContext = ctx

        // 1. Synchronously read saved values and compute initial state (zero network delay)
        val saved = readSavedSnapshot(ctx)
        expired = if (saved != null) {
            ExpiryEvaluator.isExpired(saved, ExpiryConfig.APP_VERSION_CODE)
        } else {
            false
        }

        // 2. Register ActivityLifecycleCallbacks to keep ExpiredActivity on top while locked
        application.registerActivityLifecycleCallbacks(activityLifecycleCallbacks)

        // 3. Register ProcessLifecycleOwner observer for foreground server checks
        if (!lifecycleObserverRegistered) {
            lifecycleObserverRegistered = true
            mainHandler.post {
                runCatching {
                    ProcessLifecycleOwner.get().lifecycle.addObserver(processLifecycleObserver)
                }
            }
        }

        // 4. Register ConnectivityManager.NetworkCallback for reconnect server checks
        registerNetworkCallback(ctx)

        // 5. Attach real-time Firestore snapshot listener with metadata changes
        attachSnapshotListener()
    }

    fun isExpired(): Boolean = expired

    /**
     * Guard for editing, import, save, export, share and external entry points.
     * Returns true if allowed (not expired), false if expired and action must be refused.
     */
    fun guard(context: Context, showPopupIfExpired: Boolean = true): Boolean {
        if (!expired) return true
        if (showPopupIfExpired) {
            showExpiredScreen(context)
        }
        return false
    }

    /**
     * Guard with optional toast notification for background/UI actions.
     */
    fun guardWithNotice(context: Context, showPopupIfExpired: Boolean = true): Boolean {
        if (!expired) return true
        mainHandler.post {
            if (showPopupIfExpired) {
                showExpiredScreen(context)
            } else {
                Toast.makeText(
                    context.applicationContext,
                    "This App Has Expired. Please update to continue.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        return false
    }

    fun showExpiredScreen(context: Context? = null) {
        val target = currentResumedActivityRef?.get()
            ?.takeIf { !it.isFinishing && !it.isDestroyed }
            ?: context
            ?: appContext
            ?: return
        if (target is ExpiredActivity) return
        mainHandler.post {
            if (!expired) return@post
            val resumed = currentResumedActivityRef?.get()
            if (resumed is ExpiredActivity && !resumed.isFinishing && !resumed.isDestroyed) return@post
            val launchCtx = resumed?.takeIf { !it.isFinishing && !it.isDestroyed } ?: target
            launchExpiredActivity(launchCtx)
        }
    }

    fun addListener(listener: (Boolean) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (Boolean) -> Unit) {
        listeners.remove(listener)
    }

    fun checkServerOnce() {
        if (serverFetchInFlight) return
        val db = runCatching { FirebaseFirestore.getInstance() }.getOrNull() ?: return
        serverFetchInFlight = true
        db.collection(ExpiryConfig.COLLECTION_APP_CONFIG)
            .document(ExpiryConfig.DOCUMENT_STATUS)
            .get(Source.SERVER)
            .addOnCompleteListener { task ->
                serverFetchInFlight = false
                if (task.isSuccessful) {
                    val doc = task.result
                    if (doc != null) {
                        handleSnapshot(doc, isFromCache = false)
                    }
                }
            }
    }

    private fun attachSnapshotListener() {
        if (snapshotListener != null) return
        val db = runCatching { FirebaseFirestore.getInstance() }.getOrNull()
        if (db == null) {
            scheduleRetryAttach()
            return
        }
        snapshotListener = db.collection(ExpiryConfig.COLLECTION_APP_CONFIG)
            .document(ExpiryConfig.DOCUMENT_STATUS)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null) {
                    detachSnapshotListener()
                    scheduleRetryAttach()
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener
                handleSnapshot(snapshot, isFromCache = snapshot.metadata.isFromCache)
            }
    }

    private fun detachSnapshotListener() {
        runCatching { snapshotListener?.remove() }
        snapshotListener = null
    }

    private fun scheduleRetryAttach() {
        if (retryScheduled) return
        val backoffs = ExpiryConfig.RETRY_BACKOFF_MS
        val delayMs = backoffs[retryIndex.coerceAtMost(backoffs.lastIndex)]
        if (retryIndex < backoffs.lastIndex) {
            retryIndex++
        }
        retryScheduled = true
        mainHandler.removeCallbacks(retryAttachRunnable)
        mainHandler.postDelayed(retryAttachRunnable, delayMs)
    }

    private fun resetRetryBackoff() {
        retryIndex = 0
        if (retryScheduled) {
            retryScheduled = false
            mainHandler.removeCallbacks(retryAttachRunnable)
        }
    }

    private fun handleSnapshot(doc: DocumentSnapshot, isFromCache: Boolean) {
        val rawEnabled = if (doc.exists()) doc.get(ExpiryConfig.FIELD_ENABLED) else null
        val rawMinVersion = if (doc.exists()) doc.get(ExpiryConfig.FIELD_MIN_VERSION_CODE) else null

        val decision = ExpiryEvaluator.parseAndEvaluate(
            documentExists = doc.exists(),
            rawEnabled = rawEnabled,
            rawMinVersionCode = rawMinVersion,
            appVersionCode = ExpiryConfig.APP_VERSION_CODE
        )
        if (decision !is ExpiryDecision.Valid) {
            // Missing document or wrong field type: keep saved values unchanged.
            return
        }

        if (!isFromCache) {
            resetRetryBackoff()
            appContext?.let { saveSnapshot(it, decision.snapshot) }
            setExpiredState(decision.isExpired)
        } else {
            // Cache result may lock immediately, but NEVER unlock.
            if (decision.isExpired) {
                setExpiredState(true)
            }
        }
    }

    private fun setExpiredState(nextExpired: Boolean) {
        val changed = (expired != nextExpired)
        expired = nextExpired

        if (nextExpired) {
            mainHandler.post {
                val resumed = currentResumedActivityRef?.get()
                if (resumed != null && resumed !is ExpiredActivity && !resumed.isFinishing && !resumed.isDestroyed) {
                    launchExpiredActivity(resumed)
                }
            }
        }

        if (changed) {
            mainHandler.post {
                for (l in listeners) {
                    runCatching { l(nextExpired) }
                }
            }
        }
    }

    private fun launchExpiredActivity(context: Context) {
        val now = System.currentTimeMillis()
        // Prevent rapid duplicate launch loops
        if (now - lastLaunchedExpiredAtMs < 350L) return
        lastLaunchedExpiredAtMs = now

        val intent = Intent(context, ExpiredActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
        }
        runCatching {
            context.startActivity(intent)
        }
    }

    private fun registerNetworkCallback(context: Context) {
        if (networkCallbackRegistered) return
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching {
            cm.registerNetworkCallback(request, networkCallback)
            networkCallbackRegistered = true
        }
    }

    private fun prefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(ExpiryConfig.PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun readSavedSnapshot(context: Context): ExpirySnapshot? {
        val sp = prefs(context)
        if (!sp.contains(ExpiryConfig.KEY_SAVED_ENABLED) || !sp.contains(ExpiryConfig.KEY_SAVED_MIN_VERSION_CODE)) {
            return null
        }
        return runCatching {
            val enabled = sp.getBoolean(ExpiryConfig.KEY_SAVED_ENABLED, true)
            val minVer = sp.getLong(ExpiryConfig.KEY_SAVED_MIN_VERSION_CODE, 0L)
            ExpirySnapshot(enabled = enabled, minVersionCode = minVer)
        }.getOrNull()
    }

    private fun saveSnapshot(context: Context, snapshot: ExpirySnapshot) {
        prefs(context).edit()
            .putBoolean(ExpiryConfig.KEY_SAVED_ENABLED, snapshot.enabled)
            .putLong(ExpiryConfig.KEY_SAVED_MIN_VERSION_CODE, snapshot.minVersionCode)
            .apply()
    }
}
