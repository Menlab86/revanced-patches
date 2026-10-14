package app.morphe.extension.youtube.patches.video;

import app.morphe.extension.youtube.settings.Settings;

@SuppressWarnings("unused")
public class AudioOnlyPatch {

    /**
     * Injection point. Called with the audio-only flag of a video load request.
     */
    public static boolean forceAudioOnly(boolean original) {
        return original || Settings.AUDIO_ONLY_MODE.get();
    }
}
