package app.turboready.patches.music

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.matchAllMethodIndicesForEach
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.returnEarly
import app.turboready.patches.music.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import app.turboready.patches.music.Constants.EXTENSION_CLASS
import app.turboready.patches.music.Constants.TURBOREADY_AUTHORITY
import app.turboready.patches.music.Constants.TURBOREADY_PERMISSION

/**
 * Shows the engine state from the TurboReady app in the artist line of the song, as Android Auto
 * and the media notification show it: "🟢 85 °C PUSH · Artist", during cooldown "🔵 TURBO 45 s · 93 °C · Artist".
 * The engine text comes first, so a long artist list is cut with "…" instead of the engine state.
 *
 * The patch does no OBD or Bluetooth work. It only reads TurboReady's broadcast/ContentProvider.
 * Without fresh data (TurboReady off, car off, data older than 10 s) the metadata stays original.
 */
@Suppress("unused")
val turboStatusPatch = patch(
    name = "TurboReady engine status",
    description = "Adds the engine state from the TurboReady app (oil temperature, EASY / ALMOST / PUSH, " +
        "turbo cooldown) to the artist line in Android Auto and the media notification. " +
        "Changes nothing when TurboReady has no fresh data.",
    default = true
) {
    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

    extendWith("extensions/extension.mpe")

    val testMode by booleanOption(
        key = "testMode",
        default = false,
        title = "Test mode",
        description = "Always adds the fixed text \"TurboReady TEST\" to the artist line, without TurboReady. " +
            "Use it once to check that the patch shows up in Android Auto, then patch again without it.",
        required = true
    )

    val engineAfterArtist by booleanOption(
        key = "engineAfterArtist",
        default = false,
        title = "Engine text after the artist",
        description = "Shows \"Artist · 🟢 85 °C PUSH\" instead of \"🟢 85 °C PUSH · Artist\". " +
            "Long artist names then hide the engine state, because the line is cut at the end.",
        required = true
    )

    execute {
        // 1. Manifest: hold TurboReady's permission (needed to receive its broadcast and read its
        //    provider) and declare the provider as visible (Android 11+ package visibility).
        document("AndroidManifest.xml").use { doc ->
            val manifest = doc.documentElement

            manifest.insertBefore(
                doc.createElement("uses-permission").apply {
                    setAttribute("android:name", TURBOREADY_PERMISSION)
                },
                manifest.firstChild
            )

            val queries = doc.getElementsByTagName("queries").let { list ->
                if (list.length > 0) list.item(0) as org.w3c.dom.Element
                else doc.createElement("queries").also { manifest.insertBefore(it, manifest.firstChild) }
            }
            queries.appendChild(
                doc.createElement("provider").apply {
                    setAttribute("android:authorities", TURBOREADY_AUTHORITY)
                }
            )
        }

        // 2. Test mode: the extension asks isTestMode(), which returns false unless this option is on.
        if (testMode == true) TestModeFingerprint.method.returnEarly(true)
        if (engineAfterArtist == true) EngineAfterArtistFingerprint.method.returnEarly(true)

        // 3. Before every MediaSession.setMetadata(metadata) call of the app:
        //        TurboStatus.onSession(session)
        //        metadata = TurboStatus.decorate(metadata)
        //    The original call stays in place, so other patches hooking the same call still match.
        //    A range of one register works with any register number.
        SetMetadataCallFingerprint.matchAllMethodIndicesForEach { index ->
            val (sessionRegister, metadataRegister) = getInstruction(index).registersUsed

            addInstructions(
                index,
                """
                    invoke-static/range { v$sessionRegister .. v$sessionRegister }, $EXTENSION_CLASS->onSession(Landroid/media/session/MediaSession;)V
                    invoke-static/range { v$metadataRegister .. v$metadataRegister }, $EXTENSION_CLASS->decorate(Landroid/media/MediaMetadata;)Landroid/media/MediaMetadata;
                    move-result-object v$metadataRegister
                """
            )
        }
    }
}
