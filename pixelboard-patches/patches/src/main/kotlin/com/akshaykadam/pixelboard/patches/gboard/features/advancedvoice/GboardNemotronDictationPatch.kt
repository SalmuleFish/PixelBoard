package com.akshaykadam.pixelboard.patches.gboard.features.advancedvoice

import com.akshaykadam.pixelboard.patches.gboard.shared.GBOARD_PATCHES_SETTINGS_ACTIVITY_CLASS
import com.akshaykadam.pixelboard.patches.gboard.shared.GboardMethodTarget
import com.akshaykadam.pixelboard.patches.gboard.shared.childElements
import com.akshaykadam.pixelboard.patches.gboard.shared.ensureManifestComponent
import com.akshaykadam.pixelboard.patches.gboard.shared.ensureManifestUsesPermission
import com.akshaykadam.pixelboard.patches.gboard.shared.ensureNamedManifestChild
import com.akshaykadam.pixelboard.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import com.akshaykadam.pixelboard.patches.gboard.shared.manifestAndroidAttribute
import com.akshaykadam.pixelboard.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import com.akshaykadam.pixelboard.patches.gboard.shared.runtimeabi.RuntimeCallId
import com.akshaykadam.pixelboard.patches.gboard.shared.setManifestAndroidAttribute
import com.akshaykadam.pixelboard.patches.shared.ExternalLabel
import com.akshaykadam.pixelboard.patches.shared.addInstructionsWithLabels
import com.akshaykadam.pixelboard.patches.shared.bytecodePatch
import com.akshaykadam.pixelboard.patches.shared.resourcePatch
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

internal val GBOARD_VOICE_SETTINGS_XML_PATHS =
    listOf("res/xml/setting_voice.xml", "res/xml/setting_voice_unified.xml")
internal const val LOCAL_VOICE_TYPING_KEY = "pixelboard_local_voice_typing"

private data class DictationTarget(
    val facilitator: String,
    val factory: String,
    val settings: String,
    val recognizer: String,
    val recognizerType: String,
    val wave: GboardMethodTarget,
)

private val dictationTargets = listOf(
    DictationTarget(
        "Lkki;", "Lkkj;", "Lkmy;", "Lkms;", "Lkmr;",
        GboardMethodTarget("Lfig;", "f", listOf("I", "Lfhy;", "Landroid/view/View;"), "V"),
    ),
    DictationTarget(
        "Lkqh;", "Lkqi;", "Lkti;", "Lktc;", "Lktb;",
        GboardMethodTarget("Lfkt;", "f", listOf("I", "Lfkl;", "Landroid/view/View;"), "V"),
    ),
)

private val gboardNemotronDictationBytecodePatch = bytecodePatch(
    description = "Use Nemotron as the recognition engine inside Rambler when available.",
) {
    dependsOn(gboardPatchesExtensionCarrierPatch)

    execute {
        val context = "Landroid/content/Context;"
        for ((facilitator, factory, settings, recognizer, type, wave) in dictationTargets) {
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
            wave.resolve(this).addInstructionsWithLabels(
                0,
                RuntimeCallEmitter.invoke(RuntimeCallId.NEMOTRON_TINT_WAVE, "p2, p1"),
            )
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
            ensureManifestUsesPermission(document, manifest, "com.google.android.apps.aicore.service.BIND_SERVICE")
            val application = manifest.childElements("application").first()
            ensureManifestComponent(document, application, "service", serviceName).apply {
                setManifestAndroidAttribute("exported", "true")
                setManifestAndroidAttribute("process", ":nemotron")
            }
            ensureManifestComponent(document, application, "service",
                "com.akshaykadam.pixelboard.extension.advancedvoice.LocalTextService").apply {
                setManifestAndroidAttribute("exported", "true")
                setManifestAndroidAttribute("process", ":local_text")
            }
            ensureManifestComponent(document, application, "provider", "$serviceName\$Status").apply {
                setManifestAndroidAttribute("authorities", "com.akshaykadam.pixelboard.nemotron")
                setManifestAndroidAttribute("exported", "true")
                setManifestAndroidAttribute("process", ":nemotron")
            }
            val queries = manifest.childElements("queries").firstOrNull()
                ?: document.createElement("queries").also(manifest::appendChild)
            ensureNamedManifestChild(document, queries, "package", "app.transcrypting.mobile")
            ensureNamedManifestChild(document, queries, "package", "com.google.android.aicore")
            val peerAuthority = "app.transcrypting.mobile.nemotron"
            val peerProvider = queries.childElements("provider").firstOrNull {
                it.manifestAndroidAttribute("authorities") == peerAuthority
            } ?: document.createElement("provider").also(queries::appendChild)
            peerProvider.setManifestAndroidAttribute("authorities", peerAuthority)
            manifest.getAttribute("package")
        }
        for (path in GBOARD_VOICE_SETTINGS_XML_PATHS) {
            if (!get(path, false).isFile) continue
            document(path).use { document ->
                val root = document.documentElement
                val preference = document.createElement("Preference").apply {
                    setManifestAndroidAttribute("title", "Local Voice Typing")
                    setManifestAndroidAttribute("key", LOCAL_VOICE_TYPING_KEY)
                    setManifestAndroidAttribute("persistent", "false")
                }
                preference.appendChild(document.createElement("intent").apply {
                    setManifestAndroidAttribute("action", "com.akshaykadam.pixelboard.OPEN_LOCAL_VOICE_TYPING")
                    setManifestAndroidAttribute("targetPackage", packageName)
                    setManifestAndroidAttribute("targetClass", GBOARD_PATCHES_SETTINGS_ACTIVITY_CLASS)
                })
                root.insertBefore(preference, root.childElements().firstOrNull()?.nextSibling)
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
