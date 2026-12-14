package com.securedoc.platform.application.intake.watched;

/**
 * Task 0227: where a watched-folder drop's folder went after its record. Stored by name in
 * {@code intake_observations.folder_disposition}. Only {@link #MOVED} means the folder left the incoming root.
 */
public enum FolderDisposition {
    /** Moved to the archive or problem folder: out of the incoming root. */
    MOVED,
    /** Put back in the incoming root as it was (LEAVE). */
    LEFT,
    /** Copied to the archive or problem folder and put back in the incoming root (COPY). */
    COPIED,
    /** Nothing done: the source is switched off, the folder is gone, or the claim is another owner's. */
    NOT_APPLIED,
    /** The move, copy or put-back failed. */
    FAILED
}
