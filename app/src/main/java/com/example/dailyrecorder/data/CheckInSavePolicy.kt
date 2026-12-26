package com.example.dailyrecorder.data

/** Why the check-in editor is writing the current check-in. */
enum class CheckInSaveReason {
    /**
     * Automatic save: the geocoder resolved a place name, the user used a
     * Markdown button, the editor is paused, an image was inserted, ...
     *
     * An automatic save must never create a check-in out of nothing, otherwise
     * merely opening the "new check-in" editor would leave stray points on the
     * map.
     */
    AUTO,

    /** Leaving the editor: toolbar back arrow or system back gesture. */
    EXIT,

    /** The user pressed the explicit save action. */
    EXPLICIT
}

/**
 * Decides whether the editor content must be written to storage.
 *
 * A check-in point is defined by its location, so leaving or saving the editor
 * keeps it even when it only has the place name filled in by the geocoder (or
 * no name at all). Automatic saves are stricter so they cannot create points
 * the user never asked for. Clearing the name and the note of an existing
 * check-in still deletes it.
 */
object CheckInSavePolicy {
    fun shouldPersist(
        isNew: Boolean,
        placeName: String,
        body: String,
        autoPlaceName: String?,
        reason: CheckInSaveReason
    ): Boolean {
        if (placeName.isBlank() && body.isBlank()) {
            // Only a brand-new point may be stored blank: the user just created
            // a point at the current location and has not typed anything yet.
            // An existing check-in whose text was cleared is still deleted.
            return isNew && reason != CheckInSaveReason.AUTO
        }

        // A save the user triggered always keeps the point.
        if (reason != CheckInSaveReason.AUTO) return true

        // The place name came from the geocoder and the user wrote nothing: an
        // automatic save must not turn that into a saved point.
        val onlyAutoPlace = isNew &&
            body.isBlank() &&
            autoPlaceName != null &&
            placeName.trim() == autoPlaceName
        return !onlyAutoPlace
    }
}
