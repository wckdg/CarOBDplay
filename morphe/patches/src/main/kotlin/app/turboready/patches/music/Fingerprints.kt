package app.turboready.patches.music

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.methodCall
import app.turboready.patches.music.Constants.EXTENSION_CLASS

/**
 * Every call of the framework method MediaSession.setMetadata(MediaMetadata) in the app.
 * androidx MediaSessionCompat and Media3 end up here, and Android Auto and the media
 * notification read their title/artist from this metadata.
 *
 * Calls made by extension code (ours, or Morphe's) are skipped: they set metadata on purpose.
 */
internal object SetMetadataCallFingerprint : Fingerprint(
    filters = listOf(
        methodCall(
            definingClass = "Landroid/media/session/MediaSession;",
            name = "setMetadata",
            parameters = listOf("Landroid/media/MediaMetadata;")
        )
    ),
    custom = { _, classDef ->
        !classDef.type.startsWith("Lapp/morphe/") && !classDef.type.startsWith("Lapp/turboready/")
    }
)

/** TurboStatus.isEngineAfterArtist(), switched to true by the option "Engine text after the artist". */
internal object EngineAfterArtistFingerprint : Fingerprint(
    definingClass = EXTENSION_CLASS,
    name = "isEngineAfterArtist",
    returnType = "Z",
    parameters = listOf()
)

/** TurboStatus.isTestMode(), switched to true by the "Test mode" option. */
internal object TestModeFingerprint : Fingerprint(
    definingClass = EXTENSION_CLASS,
    name = "isTestMode",
    returnType = "Z",
    parameters = listOf()
)
