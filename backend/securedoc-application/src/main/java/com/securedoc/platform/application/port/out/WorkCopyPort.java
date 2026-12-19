package com.securedoc.platform.application.port.out;

import com.securedoc.platform.application.intake.command.UploadContent;

import java.io.IOException;
import java.io.InputStream;

/**
 * A file read once into a work copy that only this server can read (encrypted, its key in memory), for a file whose own
 * place can change under it (a watched-folder file on disk). Everything after the copy (the checks, the antivirus, the
 * checksum, the stored original) reads the copy, so what is stored is exactly what was checked.
 */
public interface WorkCopyPort {

    /** Reads {@code in} to its end into a new work copy. The caller closes the copy when the file is taken in. */
    WorkCopy copy(InputStream in) throws IOException;

    /** A work copy: reads back the same bytes every time until it is closed; closing deletes it. */
    interface WorkCopy extends UploadContent, AutoCloseable {
        /** Deletes the copy; never throws. */
        @Override
        void close();
    }
}
