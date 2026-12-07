package com.akshaykadam.pixelboard.patches.gboard.features.advancedvoice

import com.akshaykadam.pixelboard.patches.gboard.shared.GBOARD_PATCHES_SETTINGS_ACTIVITY_CLASS
import com.akshaykadam.pixelboard.patches.gboard.shared.GboardMethodTarget
import com.akshaykadam.pixelboard.patches.gboard.shared.childElements
import com.akshaykadam.pixelboard.patches.gboard.shared.ensureManifestComponent
import com.akshaykadam.pixelboard.patches.gboard.shared.ensureManifestUsesPermission
import com.akshaykadam.pixelboard.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import com.akshaykadam.pixelboard.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import com.akshaykadam.pixelboard.patches.gboard.shared.runtimeabi.RuntimeCallId
import com.akshaykadam.pixelboard.patches.gboard.shared.setManifestAndroidAttribute
import com.akshaykadam.pixelboard.patches.shared.ExternalLabel
import com.akshaykadam.pixelboard.patches.shared.addInstructionsWithLabels
import com.akshaykadam.pixelboard.patches.shared.bytecodePatch
import com.akshaykadam.pixelboard.patches.shared.resourcePatch
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

internal val GBOARD_POLISHED_VOICE_SETTINGS_XML_PATHS =
    listOf("res/xml/setting_jetson_voice.xml", "res/xml/setting_rambler_voice_typing.xml")
internal val GBOARD_VOICE_SETTINGS_XML_PATHS =
    GBOARD_POLISHED_VOICE_SETTINGS_XML_PATHS + listOf("res/xml/setting_voice.xml")
internal const val LOCAL_VOICE_TYPING_KEY = "pixelboard_local_voice_typing"

private data class DictationTarget(
    val facilitator: String,
    val factory: String,
    val settings: String,
    val recognizer: String,
    val recognizerType: String,
    val extensionClass: String,
    val spanType: String,
    val wave: GboardMethodTarget,
)

private val dictationTargets = listOf(
    DictationTarget(
        "Lkqt;", "Lkqu;", "Lktt;", "Lkth;", "Lktg;",
        "Lfiu;", "Labib;",
        GboardMethodTarget("Lfme;", "f", listOf("I", "Lflw;", "Landroid/view/View;"), "V"),
    ),
    DictationTarget(
        "Lkki;", "Lkkj;", "Lkmy;", "Lkms;", "Lkmr;",
        "Lffh;", "Laakw;",
        GboardMethodTarget("Lfig;", "f", listOf("I", "Lfhy;", "Landroid/view/View;"), "V"),
    ),
    DictationTarget(
        "Lkqh;", "Lkqi;", "Lkti;", "Lktc;", "Lktb;",
        "Lfhv;", "Laary;",
        GboardMethodTarget("Lfkt;", "f", listOf("I", "Lfkl;", "Landroid/view/View;"), "V"),
    ),
)

private val gboardNemotronDictationBytecodePatch = bytecodePatch(
    description = "Use Nemotron as the recognition engine inside Rambler when available.",
) {
    dependsOn(gboardPatchesExtensionCarrierPatch)

    execute {
        val context = "Landroid/content/Context;"
        for ((facilitator, factory, settings, recognizer, type, extensionClass, spanType, wave) in dictationTargets) {
            val create = GboardMethodTarget(facilitator, "c", listOf(settings), recognizer)
                .resolveOrNull(this) ?: continue
            val resolveType = GboardMethodTarget(factory, "a", listOf(context, settings), type)
                .resolve(this)
            create.addInstructionsWithLabels(
                0,
                """
                    iget-boolean v0, p1, $settings->n:Z
                    if-eqz v0, :stock
                    iget-object v0, p0, $facilitator->c:$factory
                    iget-object v0, v0, $factory->e:$context
                    const-class v1, $recognizer
                    sget-object v2, $type->c:$type
                    ${RuntimeCallEmitter.invoke(RuntimeCallId.NEMOTRON_CREATE_RECOGNIZER, "v0, v1, v2")}
                    move-result-object v0
                    if-eqz v0, :stock
                    check-cast v0, $recognizer
                    return-object v0
                """.trimIndent(),
                ExternalLabel("stock", checkNotNull(create.implementation).instructions.first()),
            )
            resolveType.addInstructionsWithLabels(
                0,
                """
                    iget-boolean v0, p1, $settings->n:Z
                    if-eqz v0, :stock
                    ${RuntimeCallEmitter.invoke(RuntimeCallId.NEMOTRON_SHOULD_USE, "p0")}
                    move-result v0
                    if-eqz v0, :stock
                    sget-object v0, $type->c:$type
                    return-object v0
                """.trimIndent(),
                ExternalLabel("stock", checkNotNull(resolveType.implementation).instructions.first()),
            )
            val resolvedWave = wave.resolve(this)
            resolvedWave.addInstructionsWithLabels(
                0,
                RuntimeCallEmitter.invoke(RuntimeCallId.NEMOTRON_TINT_WAVE, "p2, p1"),
            )
            val extensionMutableClass = mutableClassDefByOrNull(extensionClass)
            val commitMethod = extensionMutableClass?.methods?.firstOrNull { method ->
                (method.returnType == "V" || method.returnType == "Lfiw;") &&
                    method.parameterTypes.size == 3 &&
                    method.parameterTypes[2].toString() == spanType &&
                    method.implementation != null
            }
            if (commitMethod != null) {
                val returnBranch = if (commitMethod.returnType == "V") {
                    "return-void"
                } else {
                    """
                        new-instance v0, Lfiw;
                        const-string v1, ""
                        const/4 v2, 0x0
                        invoke-direct {v0, v1, v1, v2}, Lfiw;-><init>(Ljava/lang/String;Ljava/lang/String;Lxsb;)V
                        return-object v0
                    """.trimIndent()
                }
                commitMethod.addInstructionsWithLabels(
                    0,
                    """
                        ${RuntimeCallEmitter.invoke(RuntimeCallId.NEMOTRON_TRY_COMMIT_LOCAL_SPAN, "p1 .. p3")}
                        move-result v0
                        if-eqz v0, :stock
                        $returnBranch
                    """.trimIndent(),
                    ExternalLabel("stock", checkNotNull(commitMethod.implementation).instructions.first()),
                )
            }
            val consumeEventMethod = extensionMutableClass?.methods?.firstOrNull { method ->
                method.name == "m" &&
                    method.returnType == "Z" &&
                    method.parameterTypes.size == 1 &&
                    method.implementation != null
            }
            consumeEventMethod?.addInstructionsWithLabels(
                0,
                """
                    ${RuntimeCallEmitter.invoke(RuntimeCallId.NEMOTRON_HANDLE_MIC_KEY_EVENT, "p0 .. p1")}
                    move-result v0
                    if-eqz v0, :stock
                    const/4 v0, 0x1
                    return v0
                """.trimIndent(),
                ExternalLabel("stock", checkNotNull(consumeEventMethod.implementation).instructions.first()),
            )
            val sessionStartMethod = extensionMutableClass?.methods?.firstOrNull { method ->
                method.name == "B" &&
                    method.returnType == "V" &&
                    method.parameterTypes.size == 1 &&
                    method.implementation != null
            }
            if (sessionStartMethod != null) {
                val callRef = "${sessionStartMethod.definingClass}"
                val startImpl = checkNotNull(sessionStartMethod.implementation)
                if (startImpl.instructions.none {
                        it.toString().contains("onExtensionSession")
                    }
                ) {
                    sessionStartMethod.addInstructionsWithLabels(
                        0,
                        RuntimeCallEmitter.invoke(RuntimeCallId.NEMOTRON_ON_EXTENSION_SESSION, "p0 .. p0"),
                    )
                }
            }
            val sessionStopMethod = extensionMutableClass?.methods?.firstOrNull { method ->
                method.name == "fW" &&
                    method.returnType == "V" &&
                    method.parameterTypes.isEmpty() &&
                    method.implementation != null
            }
            if (sessionStopMethod != null) {
                val stopImpl = checkNotNull(sessionStopMethod.implementation)
                if (stopImpl.instructions.none {
                        it.toString().contains("onExtensionSession")
                    }
                ) {
                    sessionStopMethod.addInstructionsWithLabels(
                        0,
                        RuntimeCallEmitter.invoke(RuntimeCallId.NEMOTRON_ON_EXTENSION_SESSION, "p0 .. p0"),
                    )
                }
            }
            val drawableType = resolvedWave.parameterTypes[1].toString()
            val waveHelperClass = resolvedWave.definingClass
            val processingController = mutableClassDefByOrNull { classDef ->
                classDef.methods.any { method ->
                    method.returnType == "V" &&
                        method.parameterTypes.isEmpty() &&
                        method.implementation?.instructions?.any { instruction ->
                            val ref = (instruction as? ReferenceInstruction)?.reference as? StringReference
                            ref?.string == "in_noiseRatio"
                        } == true
                }
            }
            val bannerMethod = processingController?.methods?.firstOrNull { method ->
                method.name == "X" &&
                    method.returnType == "V" &&
                    method.parameterTypes.size == 8 &&
                    method.parameterTypes[0].toString() == "Landroid/view/View;" &&
                    method.parameterTypes[7].toString() == "[Ljava/lang/String;" &&
                    method.implementation != null
            }
            bannerMethod?.addInstructionsWithLabels(
                0,
                """
                    move-object/from16 v0, p0
                    move-object/from16 v1, p7
                    ${RuntimeCallEmitter.invoke(RuntimeCallId.NEMOTRON_BEFORE_RAMBLER_BANNER_SHOW, "v0, v1")}
                    move-result v0
                    if-eqz v0, :stock
                    return-void
                """.trimIndent(),
                ExternalLabel("stock", checkNotNull(bannerMethod.implementation).instructions.first()),
            )
            val processingMethod = processingController?.methods?.firstOrNull { method ->
                method.returnType == "V" &&
                    method.parameterTypes.isEmpty() &&
                    method.implementation?.instructions?.any { instruction ->
                        val ref = (instruction as? ReferenceInstruction)?.reference as? StringReference
                        ref?.string == "in_noiseRatio"
                    } == true
            }
            val processingInstructions = processingMethod?.implementation?.instructions?.toList()
            if (processingInstructions != null) {
                val noiseIndex = processingInstructions.indexOfFirst { instruction ->
                    val ref = (instruction as? ReferenceInstruction)?.reference as? StringReference
                    ref?.string == "in_noiseRatio"
                }
                if (noiseIndex > 0 && noiseIndex + 1 < processingInstructions.size) {
                    var drawableReg = -1
                    for (index in (noiseIndex - 1) downTo 0) {
                        val ins = processingInstructions[index]
                        val fieldRef = (ins as? ReferenceInstruction)?.reference as? FieldReference
                        if (fieldRef?.definingClass == drawableType && ins is TwoRegisterInstruction) {
                            drawableReg = ins.registerB
                            break
                        }
                    }
                    val scratchReg = (processingInstructions[noiseIndex + 1] as? OneRegisterInstruction)?.registerA ?: -1
                    require(drawableReg >= 0 && scratchReg >= 0 && scratchReg != drawableReg) {
                        "Invalid registers for local processing dots hook: drawable=$drawableReg scratch=$scratchReg"
                    }
                    processingMethod.addInstructionsWithLabels(
                        noiseIndex,
                        """
                            const-class v$scratchReg, $waveHelperClass
                            ${RuntimeCallEmitter.invoke(RuntimeCallId.NEMOTRON_ENABLE_LOCAL_PROCESSING_DOTS, "v$drawableReg, v$scratchReg")}
                        """.trimIndent(),
                    )
                }
            }
            break
        }
    }
}

internal val gboardNemotronDictationPatch = resourcePatch {
    dependsOn(gboardNemotronDictationBytecodePatch)

    execute {
        val serviceName = "com.akshaykadam.pixelboard.extension.advancedvoice.NemotronDictationService"
        val packageName = document("AndroidManifest.xml").use { document ->
            val manifest = document.documentElement
            ensureManifestUsesPermission(document, manifest, "android.permission.INTERNET")
            ensureManifestUsesPermission(document, manifest, "android.permission.ACCESS_NETWORK_STATE")
            val application = manifest.childElements("application").first()
            ensureManifestComponent(document, application, "service", serviceName).apply {
                setManifestAndroidAttribute("exported", "false")
                setManifestAndroidAttribute("process", ":nemotron")
            }
            application.childElements("processes").firstOrNull()?.let { processes ->
                val alreadyDeclared = processes.childElements("process").any { element ->
                    element.getAttribute("android:process") == ":nemotron" ||
                        element.getAttributeNS("http://schemas.android.com/apk/res/android", "process") == ":nemotron"
                }
                if (!alreadyDeclared) {
                    processes.appendChild(
                        document.createElement("process").apply {
                            setManifestAndroidAttribute("process", ":nemotron")
                        },
                    )
                }
            }
            manifest.getAttribute("package")
        }
        val targetPaths = GBOARD_POLISHED_VOICE_SETTINGS_XML_PATHS
            .filter { get(it, false).isFile }
            .ifEmpty { listOf("res/xml/setting_voice.xml").filter { get(it, false).isFile } }
        for (path in targetPaths) {
            document(path).use { document ->
                val root = document.documentElement
                val preference = document.createElement("Preference").apply {
                    setManifestAndroidAttribute("title", "Local Voice Typing")
                    setManifestAndroidAttribute("summary", "PixelBoard · Dictado en español sin conexión")
                    setManifestAndroidAttribute("key", LOCAL_VOICE_TYPING_KEY)
                    setManifestAndroidAttribute("persistent", "false")
                }
                preference.appendChild(document.createElement("intent").apply {
                    setManifestAndroidAttribute("action", "com.akshaykadam.pixelboard.OPEN_LOCAL_VOICE_TYPING")
                    setManifestAndroidAttribute("targetPackage", packageName)
                    setManifestAndroidAttribute("targetClass", GBOARD_PATCHES_SETTINGS_ACTIVITY_CLASS)
                })
                if (path in GBOARD_POLISHED_VOICE_SETTINGS_XML_PATHS) {
                    val category = document.createElement("androidx.preference.PreferenceCategory")
                    category.appendChild(preference)
                    root.insertBefore(category, root.firstChild)
                } else {
                    root.insertBefore(preference, root.childElements().firstOrNull()?.nextSibling)
                }
            }
        }

        val resources = object {}.javaClass.classLoader
        // Android loads these directly from the APK when extractNativeLibs is false.
        val compressionFile = get("AndroidManifest.xml").parentFile.resolve("uncompressed-files.json")
        val compression = if (compressionFile.isFile) {
            JsonParser.parseString(compressionFile.readText()).asJsonObject
        } else {
            JsonObject()
        }
        val paths = compression.getAsJsonArray("paths") ?: JsonArray().also { compression.add("paths", it) }
        for (library in listOf("libonnxruntime.so", "libsherpa-onnx-jni.so", "libpixelboard_dictation_text.so")) {
            val path = "lib/arm64-v8a/$library"
            val source = checkNotNull(resources.getResourceAsStream("nemotron/jni/${path.removePrefix("lib/")}")) {
                "Missing local dictation library: $path"
            }
            source.use { input ->
                val target = get(path, false)
                target.parentFile.mkdirs()
                target.outputStream().use { input.copyTo(it) }
            }
            if (paths.none { it.asString == path }) paths.add(path)
        }
        compressionFile.writeText(compression.toString())
        checkNotNull(resources.getResourceAsStream("nemotron/llama.cpp.LICENSE")).use { input ->
            val license = get("assets/pixelboard/llama.cpp.LICENSE", false)
            license.parentFile.mkdirs()
            license.outputStream().use { input.copyTo(it) }
        }
    }
}
