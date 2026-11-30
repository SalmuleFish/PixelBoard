package com.akshaykadam.pixelboard.patches.gboard.features.advancedvoice

import com.akshaykadam.pixelboard.patches.gboard.shared.GboardMethodTarget
import com.akshaykadam.pixelboard.patches.gboard.shared.applyVoidExitLifecycleDelegate
import com.akshaykadam.pixelboard.patches.gboard.shared.childElements
import com.akshaykadam.pixelboard.patches.gboard.shared.ensureNamedManifestChild
import com.akshaykadam.pixelboard.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import com.akshaykadam.pixelboard.patches.gboard.shared.isMethodReference
import com.akshaykadam.pixelboard.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import com.akshaykadam.pixelboard.patches.gboard.shared.runtimeabi.RuntimeCallId
import com.akshaykadam.pixelboard.patches.shared.ExternalLabel
import com.akshaykadam.pixelboard.patches.shared.addInstructionsWithLabels
import com.akshaykadam.pixelboard.patches.shared.bytecodePatch
import com.akshaykadam.pixelboard.patches.shared.resourcePatch
import com.android.tools.smali.dexlib2.AccessFlags

private val dictationTargets = listOf(
    Triple("Lpbk;", "Loak;", "Lpva;"),
    Triple("Lphr;", "Lohe;", "Lqbc;"),
)

private val gboardNemotronDictationBytecodePatch = bytecodePatch(
    description = "Route mic taps to the local Nemotron recognition service when available.",
) {
    dependsOn(gboardPatchesExtensionCarrierPatch)

    execute {
        for ((ime, event, action) in dictationTargets) {
            val dispatch = GboardMethodTarget(ime, "dG", listOf(event), "V").resolveOrNull(this)
                ?: continue
            val implementation = checkNotNull(dispatch.implementation)
            check(implementation.registerCount > 2)
            val helper = GboardMethodTarget(ime, "pixelboardDictateWithNemotron", listOf(event), "Z")
            if (implementation.instructions.any { it.isMethodReference(helper.reference) }) break

            helper.installHelper(
                context = this,
                name = helper.name,
                accessFlags = AccessFlags.PRIVATE.value,
                registerCount = 5,
                body = """
                    invoke-virtual {p1}, $event->g()$action
                    move-result-object v0
                    if-eqz v0, :stock
                    iget v1, v0, $action->c:I
                    const/16 v2, -10042
                    if-ne v1, v2, :stock
                    iget-object v0, v0, $action->e:Ljava/lang/Object;
                    if-nez v0, :stock
                    ${RuntimeCallEmitter.invoke(RuntimeCallId.NEMOTRON_DICTATION_ON_MIC_PRESSED, "p0")}
                    move-result v0
                    return v0
                    :stock
                    const/4 v0, 0x0
                    return v0
                """.trimIndent(),
            )
            dispatch.addInstructionsWithLabels(
                2,
                """
                    invoke-direct {p0, p1}, ${helper.reference}
                    move-result v0
                    if-eqz v0, :continue_dispatch
                    return-void
                """.trimIndent(),
                ExternalLabel("continue_dispatch", implementation.instructions[2]),
            )
            listOf(
                "onStartInput" to listOf("Landroid/view/inputmethod/EditorInfo;", "Z"),
                "onFinishInputView" to listOf("Z"),
                "onWindowHidden" to emptyList(),
                "onDestroy" to emptyList(),
            ).forEach { (name, parameters) ->
                GboardMethodTarget(ime, name, parameters, "V").resolve(this)
                    .applyVoidExitLifecycleDelegate(RuntimeCallId.NEMOTRON_DICTATION_CANCEL, "")
            }
            break
        }
    }
}

internal val gboardNemotronDictationPatch = resourcePatch {
    dependsOn(gboardNemotronDictationBytecodePatch)

    execute {
        document("AndroidManifest.xml").use { document ->
            val manifest = document.documentElement
            val queries = manifest.childElements("queries").firstOrNull()
                ?: document.createElement("queries").also(manifest::appendChild)
            ensureNamedManifestChild(document, queries, "package", "app.transcrypting.mobile")
        }
    }
}
