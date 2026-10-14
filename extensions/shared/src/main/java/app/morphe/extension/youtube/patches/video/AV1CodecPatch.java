package app.morphe.extension.youtube.patches.video;

import app.morphe.extension.youtube.settings.Settings;

@SuppressWarnings("unused")
public class AV1CodecPatch {

    /**
     * Injection point.
     *
     * @return false to report AV1 as unsupported, so YouTube falls back to VP9.
     */
    public static boolean disableAV1Codec() {
        return !Settings.DISABLE_AV1_CODEC.get();
    }
}
