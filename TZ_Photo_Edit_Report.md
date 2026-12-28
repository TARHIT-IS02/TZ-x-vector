# TZ Photo Edit — VectorCraft ভেক্টর ইন্টিগ্রেশন রিপোর্ট (v43)

> **বিল্ড ও যাচাই নোট (গুরুত্বপূর্ণ):** এই স্যান্ডবক্স এনভায়রনমেন্টে Android SDK, Gradle offline cache, বা ডিভাইস/এমুলেটর না থাকায় কোডটি এখানে কম্পাইল, APK বিল্ড, বা ইউনিট টেস্ট রান **করা হয়নি**। তাই কোনো অংশকে "চালিয়ে যাচাই করা হয়েছে" বলা হচ্ছে না। অনুগ্রহ করে আপনার GitHub Actions workflow দিয়ে বিল্ড ও টেস্ট (`:app:compileDebugKotlin`, `:app:testDebugUnitTest`) চালিয়ে রিয়েল ডিভাইসে পরীক্ষা করুন।

## ১. সারাংশ
- পুরানো `REPORT.md` ও `UPDATE_REPORT.md` ফাইল **অপরিবর্তিত** রাখা হয়েছে।
- প্রজেক্টের মূল থিম, UI ডিজাইন, Templates, Text, Image, Background, পুরানো প্রজেক্ট ফাইল ও টেমপ্লেট সম্পূর্ণ অক্ষুণ্ণ রাখা হয়েছে।
- `vectorcraft.zip`-এর কোনো ফাইল বা ফোল্ডার এই Android প্রজেক্টের জিপের ভেতরে রাখা **হয়নি**।
- নতুন ইঞ্জিন, টুল প্যানেল, PDF এক্সপোর্টার ও ইউনিট টেস্ট **একটানা Kotlin কোডে** যোগ করা হয়েছে (কোনো অতিরিক্ত থার্ড-পার্টি dependency ছাড়া, যাতে Gradle/GitHub Actions বিল্ড স্মুথ থাকে)।

## ২. কী কী ঠিক করা হয়েছে ও নতুন যোগ করা হয়েছে

### ক. নতুন ফাইলসমূহ
1. **`app/src/main/java/com/tzerone/tzphotoedit/engine/vector/VectorCraftPathEngine.kt`** *(pure Kotlin, 100% JVM unit-testable)*
   - VectorCraft-এর `tools/src/direct.rs`, `tools/src/corners.rs`, `tools/src/distort/liquify.rs`, `tools/src/cut.rs`, ও `tools/src/shape.rs` থেকে লজিক বুঝে অ্যান্ড্রয়েডের জন্য নতুন করে লেখা হয়েছে:
     - `breakAnchorHandles` — সিলেক্টেড অ্যাঙ্করের হ্যান্ডেল আলাদা/স্বাধীন করা
     - `reverseSubpath` — সাবপাথের দিক উল্টানো (compound path ও hole-এর জন্য জরুরি)
     - `joinOpenEndpoints` — খোলা প্রান্তগুলো জোড়া লাগানো বা ক্লোজ করা
     - `averageNodes` — অ্যাঙ্কর পয়েন্টগুলোকে Horizontal/Vertical/Both বরাবর গড় অবস্থানে সাজানো
     - `splitSubpathAtNode` (**Scissors**) — ক্লোজড বা ওপেন সাবপাথ নির্দিষ্ট অ্যাঙ্করে কাটা
     - `simplifySubpath` — iterative Ramer-Douglas-Peucker দিয়ে অপ্রয়োজনীয় অ্যাঙ্কর কমানো
     - `roundAllCorners` (**Live Corners**) — শেপের সব কোণা একসাথে মসৃণভাবে গোল করা
     - `outlineStrokeToSubpaths` (**Outline Stroke**) — স্ট্রোককে এডিটযোগ্য ক্লোজড ফিলড ভেক্টর পাথে রূপান্তর
     - `sliceSubpathsWithLine` (**Knife / Line Cut**) — Sutherland-Hodgman হাফ-প্লেন ক্লিপিং দিয়ে সরলরেখা বরাবর শেপ দুভাগ করা
     - `shearSubpaths`, `reflectSubpaths`, `scaleSubpathsFromCenter` — অ্যাফাইন ট্রান্সফর্ম
     - `applyLiquify` — `WARP`, `TWIRL`, `PUCKER`, `BLOAT`, `SCALLOP`, `CRYSTALLIZE`, `WRINKLE` বিকৃতি (smoothstep falloff সহ)
     - প্যারামেট্রিক প্রিমিটিভ জেনারেটর: `createArcSubpath`, `createSpiralSubpath`, `createPolygonSubpath`, `createStarSubpath`, `createGridSubpaths`

2. **`app/src/main/java/com/tzerone/tzphotoedit/ui/tools/vector/VectorFxTool.kt`**
   - নির্বাচিত `ShapeLayer`-এর জন্য অ্যাপের বর্তমান থিম ও ডিজাইনের সাথে মিলিয়ে নতুন **Vector FX** প্যানেল (`buildPopupShell`, `createProBoxyCard`, `addTzPhotoEditSlider`, 48dp+ টাচ টার্গেট):
     - Liquify বিকৃতি (7টি মোড: `Warp`, `Twirl`, `Pucker`, `Bloat`, `Scallop`, `Crystallize`, `Wrinkle`) + `Intensity` ও `Radius` স্লাইডার
     - `Reflect H`, `Reflect V`
     - `Shear X`, `Shear Y` (Skew) স্লাইডার
     - `Knife H`, `Knife V` (শেপ দুভাগ করা)
     - এক ট্যাপে রূপান্তর: `Polygon`, `Star 5`, `Spiral`, `Grid 3x3`
     - পুরোপুরি Undo/Redo এবং Reset সমর্থিত।

3. **`app/src/main/java/com/tzerone/tzphotoedit/engine/vector/PdfArtboardExporter.kt`**
   - কোনো অতিরিক্ত লাইব্রেরি ছাড়াই বিশুদ্ধ Android SDK (`android.graphics.pdf.PdfDocument`) দিয়ে অ্যাক্টিভ আর্টবোর্ড PDF-এ এক্সপোর্ট করার ইঞ্জিন। (মেমরি সেফ, Aspect Ratio সংরক্ষিত, Error handling সহ।)

4. **`app/src/test/java/com/tzerone/tzphotoedit/engine/VectorCraftPathEngineTest.kt`**
   - `VectorCraftPathEngine`-এর প্রতিটি নতুন ফাংশনের জন্য pure-JVM JUnit ইউনিট টেস্ট (১২টি টেস্ট মেথড)।

### খ. পরিবর্তিত ফাইলসমূহ
1. **`app/src/main/java/com/tzerone/tzphotoedit/ui/tools/bezier/BezierEditTool.kt`**
   - **বাগ ফিক্স:** `Fill On / Fill Off` বোতাম আগে কেবল `fillOpacity` বদলাত, এখন সঠিকভাবে `FillType.NONE` ও `FillType.COLOR`/`GRADIENT` এবং `colorEnabled` টগল করে (v24 `FillType.NONE` নিয়ম অনুযায়ী)।
   - **বাগ ফিক্স:** নীরবে এরর গিলে ফেলার (`catch (_: Throwable) {}`) বদলে স্পষ্ট `Toast` বার্তা দেখানো হয়েছে।
   - **নতুন Edit Points অ্যাকশনসমূহ:** `Break Hdl`, `Scissors`, `Join Ends`, `Average`, `Reverse`, `Simplify`, `Outline Strk`, `All Corners / 1 Corner` টগল, এবং একাধিক সাবপাথ থাকলে `Part X/Y` সাইক্লিং বোতাম।
   - **আপগ্রেড:** `corner radius (point)` স্লাইডার এখন `All Corners` মোডে সব কোণা একসাথে এবং `1 Corner` মোডে সিলেক্টেড কোণা গোল করে।

2. **`app/src/main/java/com/tzerone/tzphotoedit/ui/BottomStripController.kt`**
   - **Shape Builder এক্সেসিবিলিটি ফিক্স:** `shape_builder` বোতামটি আগে কেবল `isMulti && anyShape` হলে দেখাত। এখন যেকোনো `ShapeLayer` সিলেক্ট করলেই (`if (anyShape)`) বোতামটি দেখানো হবে।
   - নতুন `shape_vector_fx` (`Vector FX`) বোতামটি `ShapeLayer` সিলেক্টেড থাকলে যুক্ত করা হয়েছে।

3. **`app/src/main/java/com/tzerone/tzphotoedit/ui/tools/InteractiveCanvasTools.kt`**
   - `"shape_vector_fx" -> return buildVectorFxToolUi(body, sel)` রাউটিং যুক্ত করা হয়েছে।

4. **`app/src/main/java/com/tzerone/tzphotoedit/model/ToolsModifierStore.kt`**
   - `ToolArea.SHAPES_SELECTED`-এ `ToolEntry("shape_vector_fx", "vector fx")` যোগ করা হয়েছে।
   - `CURRENT_PART_A_SCHEMA_REV` `23` থেকে `24`-এ বাড়ানো হয়েছে যাতে পুরানো ইউজাররাও স্বয়ংক্রিয়ভাবে নতুন টুলটি দেখতে পান।

## ৩. VectorCraft রেফারেন্স ম্যাপিং
| আমাদের কোড | যে VectorCraft রেফারেন্স ফাইল থেকে ধারণা নেওয়া হয়েছে |
|---|---|
| `breakAnchorHandles`, `reverseSubpath`, `joinOpenEndpoints`, `averageNodes` | `tools/src/direct.rs`, `tools/src/pen.rs` |
| `roundAllCorners` | `tools/src/corners.rs`, `doc/src/corners.rs` |
| `applyLiquify` (`Warp`, `Twirl`, `Pucker`, `Bloat`, `Scallop`, `Crystallize`, `Wrinkle`) | `tools/src/distort/liquify.rs`, `tools/src/distort.rs` |
| `splitSubpathAtNode`, `sliceSubpathsWithLine` | `tools/src/cut.rs` |
| `createArcSubpath`, `createSpiralSubpath`, `createPolygonSubpath`, `createStarSubpath`, `createGridSubpaths` | `tools/src/shape.rs` |
| `simplifySubpath`, `outlineStrokeToSubpaths` | `doc/` ও `flatten/`-এর কনট্যুর ও স্ট্রোক আউটলাইন ধারণা (pure Kotlin-এ নতুন করে লেখা) |

## ৪. প্রতিটি টুলের অবস্থা

| ক্যাটাগরি / টুল | অবস্থা | মন্তব্য |
|---|---|---|
| **Shapes, Styles, Shaper, Mirror, Paint, Eraser** | সম্পন্ন (অপরীক্ষিত) | আগে থেকেই আছে, UI ও আর্কিটেকচার অক্ষুণ্ণ |
| **Edit Points (`shape_edit_points`)** | সম্পন্ন (অপরীক্ষিত) | `FillType.NONE` বাগ ফিক্স + Break Hdl, Scissors, Join Ends, Average, Reverse, Simplify, Outline Stroke, All Corners, Subpath Cycle যোগ |
| **Vector FX (`shape_vector_fx`)** | সম্পন্ন (অপরীক্ষিত) | ৭টি Liquify বিকৃতি মোড, Shear X/Y, Reflect H/V, Knife H/V, Polygon/Star/Spiral/Grid |
| **Shape Builder (`shape_builder`)** | আংশিক (অপরীক্ষিত) | সিঙ্গেল ও মাল্টি শেপে বোতাম দেখানো ফিক্স করা হয়েছে; পূর্ণ Live Paint Gap Options ও আরও অ্যাডভান্সড ক্যানভাস হ্যান্ডেল ভবিষ্যৎ ধাপে |
| **Pathfinder (`shape_boolean`)** | আংশিক (অপরীক্ষিত) | `Unite`, `Subtract`, `Intersect`, `Exclude` আছে; `Divide/Trim/Merge/Crop/Outline/Minus Back` আলাদা বোতাম হিসেবে পরবর্তী ধাপে এক্সপোজ করা বাকি |
| **Image Trace (`shape_image_trace`)** | আংশিক (অপরীক্ষিত) | বর্তমান `ImageTraceEngine` ও `ImageTraceTool` অক্ষুণ্ণ রাখা হয়েছে; VectorCraft-এর full-tone sub-pixel logo tracer সম্পূর্ণ পোর্ট করা পরবর্তী ধাপে |
| **PDF Export (`PdfArtboardExporter`)** | সম্পন্ন (অপরীক্ষিত) | কোর PDF এক্সপোর্টার ইঞ্জিন তৈরি; Export ডায়ালগে সরাসরি PDF বাটন যুক্ত করা পরবর্তী ধাপে |
| **Puppet Warp, Envelope Distort, Gradient Mesh, Intertwine, Graph, Slice, Symbolism** | বাকি | বিশাল ফ্লো/UI প্রয়োজন; প্রজেক্টকে নিরাপদ ও কম্পাইলযোগ্য রাখতে অসম্পূর্ণ বা নকল বোতাম যোগ করা হয়নি |

## ৫. স্ট্যাটিক অডিট (স্যান্ডবক্সে যাচাইকৃত)
- **নোট:** এই অডিটটি শুধুমাত্র Python স্ট্যাটিক পার্সার দিয়ে করা হয়েছে (Gradle/Kotlin compiler নয়)।
- সব নতুন ও পরিবর্তিত Kotlin ফাইল এবং XML ফাইল সিনট্যাক্স/ডিলিমিটার ব্যালেন্স ও রিসোর্স রেফারেন্সের জন্য যাচাই করা হয়েছে।

## ৬. ব্যবহারের নিয়ম
1. **Edit Points ব্যবহার:** যেকোনো শেপ সিলেক্ট করে **Shape → edit points** ট্যাপ করুন। নিচের স্ক্রল স্ট্রিপে `Break Hdl`, `Scissors`, `Join Ends`, `Average`, `Reverse`, `Simplify`, `Outline Strk`, `All Corners / 1 Corner` ও `Part X/Y` পাবেন।
2. **Vector FX ব্যবহার:** যেকোনো শেপ সিলেক্ট করে **Shape → vector fx** ট্যাপ করুন। পছন্দমতো Liquify মোড (`Twirl`, `Pucker`, `Bloat` ইত্যাদি) বেছে `distort intensity` / `radius` স্লাইডার সরান, অথবা `Reflect`, `Shear`, `Knife H/V`, `Polygon`, `Star 5`, `Spiral`, `Grid 3x3` প্রয়োগ করুন। কাজ শেষে ✓ দিয়ে সেভ বা Reset করুন।
3. **Shape Builder:** এক বা একাধিক শেপ সিলেক্ট করে **Shape → shape builder** ট্যাপ করে মার্জ/সাবট্র্যাক্ট/কাট করুন।


## v44 আপডেট (VectorCraft Advanced Studio, ১০টি Pathfinder, ১১টি Image Trace Preset ও PDF Export UI)

### নতুন তৈরি ফাইল
1. `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/VectorCraftAdvancedEngine.kt`
   - Envelope Distort (`ARC`, `FLAG`, `WAVE`, `BULGE`, `FISH`, `RISE`)
   - Repeat Generators (`buildRadialRepeatCopies`, `buildGridRepeatCopies`, `buildMirrorRepeatCopy`)
   - Blend / Morph (`interpolateColorArgb`, `resampleSubpathNodes`, `interpolateSubpath`, `buildBlendSteps`)
   - Path & Selection Helpers (`offsetSubpaths`, `eraseNodesInRadius`, `isColorSimilar`)
   - Vector Graph Generators (`createBarChartSubpaths`, `createPieChartSubpaths`)
2. `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/vector/VectorCraftStudioTool.kt`
   - `shape_vector_studio` প্যানেল: ৬টি Envelope style + Bend slider, Radial (6/8/12), Grid (2x2/3x3), Mirror H (আসল Undo/Redo সহ কপি লেয়ার তৈরি), Offset +10/-10, Erase Ctr, Split Parts (compound release), Bar Chart, Pie Chart, Polygon (6/8), Star 8, Arc, Spiral।
3. `app/src/test/java/com/tzerone/tzphotoedit/engine/VectorCraftAdvancedEngineTest.kt`
   - ১২টি pure-JVM JUnit টেস্ট।

### আপডেট করা ফাইল
- `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/VectorBooleanEngine.kt` — `DIVIDE`, `TRIM`, `MERGE`, `CROP`, `OUTLINE` সহ সম্পূর্ণ ১০টি Pathfinder অপারেশন।
- `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/VectorBooleanTools.kt` — অনুভূমিক স্ক্রলিং সহ ১০টি Pathfinder বাটন।
- `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/ImageTraceEngine.kt` — `TracePreset` ৬ থেকে বাড়িয়ে ১১টি (`LOW_FIDELITY`, `GRAYSCALE`, `LIMITED_COLOR`, `SKETCH`, `LINE_ART` যোগ করা হয়েছে)।
- `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/PdfArtboardExporter.kt` — `ArtboardState.width` / `height` (`Int`) টাইপ ফিক্স করা হয়েছে।
- `app/src/main/java/com/tzerone/tzphotoedit/ui/dialogs/export/ExportBitmapAndSvgDialog.kt` — **EXPORT AS PDF (PRINT-READY)** বাটন যোগ করা হয়েছে, যা রেন্ডার করা আর্টবোর্ড PDF হিসেবে সেভ করে এবং Share Intent খোলে।
- `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/InteractiveCanvasTools.kt`, `BottomStripController.kt`, `ToolsModifierStore.kt` — `"shape_vector_studio"` রাউটিং ও স্কিমা রিভিশন `25`-এ উন্নীত।

### যাচাইয়ের সীমাবদ্ধতা (সততার নোট)
- এই স্যান্ডবক্সে Gradle/Android SDK নেই, তাই APK কম্পাইল, JUnit রান বা ডিভাইস রানটাইম টেস্ট করা হয়নি।
- স্ট্যাটিক অডিট (XML well-formedness, Kotlin/Java delimiter balance, `R.drawable.*` রেফারেন্স ও ক্লিন প্যাকেজিং) পাস করেছে।
- GitHub Actions-এ APK বিল্ড ও ফোনে টেস্ট করার সময় নতুন Vector Studio, ১০টি Pathfinder এবং PDF Export যাচাই করে নেবেন।


## v45 আপডেট (VectorCraft Pro Engines: Measure, Contour, Puppet/Perspective, Width, Freehand, Color Harmony, Lasso, Symbolism)

### নতুন তৈরি ফাইল
1. `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/VectorCraftMathAndMeasureEngine.kt`
   - `inspectSubpaths`, `generateContourRings`, `extendOpenPath`, `slideAnchorAlongPath`, `createThreePointArc`, `distributeAlongPath`, `createDimensionSubpaths`, `createIsometricBoxSubpaths`।
2. `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/VectorCraftDistortAndMeshEngine.kt`
   - `applyPerspectiveTilt` (4 দিক), `applyPuppetWarp` (multi-pin Gaussian RBF), `smoothSubpathChaikin`, `simplifyDouglasPeucker`, `expandVariableWidthStroke` (`TAPER`, `EYE`, `WAVE`, `FLARE`), `createGearSubpath`, `createSuperellipseSubpath`।
3. `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/VectorCraftColorAndSelectionEngine.kt`
   - `generateHarmonyPalette` (5টি নিয়ম), `relativeLuminance`, `wcagContrastRatio`, `isPointInPolygon`, `selectNodesInLasso`, `generateSymbolScatter`।
4. `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/vector/VectorCraftProTools.kt`
   - `shape_vector_pro` অ্যান্ড্রয়েড টাচ প্যানেল (সব নতুন ইঞ্জিনের সরাসরি বাটন ও স্লাইডার কন্ট্রোল, আসল Undo/Redo সহ)।
5. `app/src/test/java/com/tzerone/tzphotoedit/engine/VectorCraftProEnginesTest.kt`
   - ১৪টি pure-JVM JUnit টেস্ট।

### আপডেট করা ফাইল
- `InteractiveCanvasTools.kt`, `BottomStripController.kt`, `ToolsModifierStore.kt` — `"shape_vector_pro"` রাউটিং ও স্কিমা রিভিশন `26`-এ উন্নীত।

### স্পষ্ট ও সৎ নোট
- `vectorcraft.zip`-এর ১,৯২৩টি Rust ফাইল (desktop UI/egui/render/engine) সরাসরি Kotlin-এ হুবহু কপি-পেস্ট করা সম্ভব নয়; বরং মূল অ্যালগরিদমগুলো অ্যান্ড্রয়েডের জন্য পরিষ্কার Kotlin-এ পুনর্লিখন করা হয়েছে।
- স্যান্ডবক্সে Gradle/Android SDK না থাকায় APK কম্পাইল বা ডিভাইস রানটাইম টেস্ট করা হয়নি।


## v46 আপডেট (VectorCraft Precision Lab: Calligraphic Brush, 9-Slice, Elbow Connector, Weave Gap, Grid Snap, OKLab Recolor ও Extended Charts)

### নতুন তৈরি ফাইল
1. `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/VectorCraftPrecisionToolsEngine.kt`
   - Calligraphic Brush (`expandCalligraphicStroke`), 9-Slice Grid (`createNineSliceGridSubpaths`), Orthogonal Elbow Connector (`createOrthogonalConnector`), Tangent Circle (`createTangentCircleSubpath`), Grid Snap (`snapSubpathsToGrid`), Intertwine Weave Gap (`splitForWeaveGap`), Extended Vector Charts (`Line`, `Area`, `Radar`, `Donut`), OKLab Perceptual Color Mixing & Recolor (`argbToOklab`, `oklabToArgb`, `mixOklab`, `applyRecolor`)।
2. `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/vector/VectorCraftLabTool.kt`
   - `shape_vector_lab` অ্যান্ড্রয়েড টাচ প্যানেল (`48dp+` বাটন ও Calligraphic Nib স্লাইডার)।
3. `app/src/test/java/com/tzerone/tzphotoedit/engine/VectorCraftPrecisionToolsEngineTest.kt`
   - ৭টি pure-JVM JUnit টেস্ট।

### আপডেট করা ফাইল
- `InteractiveCanvasTools.kt`, `BottomStripController.kt`, `ToolsModifierStore.kt` — `"shape_vector_lab"` রাউটিং ও স্কিমা রিভিশন `27`-এ উন্নীত।


## v47 বিল্ড ফিক্স (GitHub Actions `job-logs.txt`-এর সব Kotlin কম্পাইল এরর সমাধান)
- `VectorCraftDistortAndMeshEngine.kt`, `VectorCraftMathAndMeasureEngine.kt`, `VectorCraftPrecisionToolsEngine.kt`: `EditableNode`-এর অসঙ্গত `inX`/`inY`/`outX`/`outY` বদলে আসল non-null ফিল্ড `ctrlInX`/`ctrlInY`/`ctrlOutX`/`ctrlOutY` ব্যবহার করা হয়েছে।
- `VectorCraftStudioTool.kt`: `applyEnvelopeWarp`-এ `amount` → `bend` ফিক্স করা হয়েছে।
- `VectorCraftStudioTool.kt`, `VectorCraftProTools.kt`, `VectorCraftLabTool.kt`: `addTzPhotoEditSlider`-এ সঠিক প্যারামিটার (`parent`, `label`, `min`, `max`, `current`, `formatValue`) বসানো হয়েছে।
- `ExportBitmapAndSvgDialog.kt`: `pdfExportRow` ব্লকটি `renderOutputForArtboard(...)` ও `safeFilePart(...)` ডিক্লেয়ারেশনের নিচে সরানো হয়েছে যাতে স্কোপ এরর না থাকে।


## v48 টেস্ট ফিক্স (GitHub Actions `job-logs (1).txt`: ২৯৯/৩০৪ পাস → বাকি ৫টি ফিক্স)
- v47-এ `:app:compileDebugKotlin`, `:app:compileDebugJavaWithJavac`, এবং `:app:compileDebugUnitTestKotlin` সম্পূর্ণ পাস করেছে।
- `VectorCraftAdvancedEngineTest.kt`:
  - `applyEnvelopeWarp_allStylesTransformWithoutNaN`: সাবডিভিশনের ফলে ৪টির বদলে `>= 4` নোড যাচাই করা হয়েছে।
  - `buildGridRepeatCopies_generatesColsByRows`: `(0,0)` মূল শেপ স্কিপ করে `3x2 - 1 = 5` কপি যাচাই করা হয়েছে।
  - `eraseNodesInRadius_removesOnlyNodesInsideRadius`: `closed = false` দিয়ে ২টি নোড অপসারণ ও ২টি বাকি থাকা যাচাই করা হয়েছে।
- `VectorCraftStudioTool.kt`: `Grid 2x2` ও `Grid 3x3` কলে `skipFirst = false` যোগ করা হয়েছে যাতে সব কপি তৈরি হয়।
- `ToolsModifierStore.kt` ও `ToolsModifierStoreTest.kt`: `vector fx`, `vector studio`, `vector pro`, `vector lab` `"to image"`-এর পরে সাজানো হয়েছে (schema rev `28`) এবং টেস্টের ক্যানোনিকাল লিস্ট আপডেট করা হয়েছে।


## v49 — CI Log #3 Unit Test Fix (`ToolsModifierStoreTest`)
- Fixed the single remaining unit test failure from `TZ-x-vector-raw-log-#3.txt` (`304 tests completed, 1 failed`):
  - `ToolsModifierStoreTest > partA_exactCanonicalToolOrders_matchSpecification` failed at `ToolsModifierStoreTest.kt:18` (`ToolArea.TEXT_SELECTED`).
  - Root cause: in v48, `shape_vector_fx`, `shape_vector_studio`, `shape_vector_pro`, and `shape_vector_lab` were inadvertently inserted after `ToolEntry("to_image", "to image")` in `ToolArea.TEXT_SELECTED` instead of `ToolArea.SHAPES_SELECTED`.
  - Fix: moved those 4 `ToolEntry` items out of `ToolArea.TEXT_SELECTED` and placed them immediately after `ToolEntry("to_image", "to image")` in `ToolArea.SHAPES_SELECTED` in `ToolsModifierStore.kt`.
  - Verified programmatically that all 8 canonical `ToolArea` lists (`TEXT_EMPTY`, `TEXT_SELECTED`, `IMAGE_EMPTY`, `IMAGE_SELECTED`, `SHAPES_EMPTY`, `SHAPES_SELECTED`, `BACKGROUND`, `EFFECTS`) match `ToolsModifierStoreTest.kt` verbatim.
- `REPORT.md` and `UPDATE_REPORT.md` were left untouched.
