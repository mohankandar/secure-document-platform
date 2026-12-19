package com.securedoc.platform.infrastructure.intake;

import com.securedoc.platform.application.port.out.WorkCopyPort;
import com.securedoc.platform.infrastructure.pdf.SealedWorkFile;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/** A work copy as a {@link SealedWorkFile} in the work folder: encrypted on disk, its key in this object's memory only. */
@Component
public class SealedWorkCopyAdapter implements WorkCopyPort {

    @Override
    public WorkCopy copy(InputStream in) throws IOException {
        SealedWorkFile file = SealedWorkFile.create("securedoc-intake-");
        long length;
        try {
            length = file.write(in);
        } catch (IOException | RuntimeException e) {
            file.close();
            throw e;
        }
        return new WorkCopy() {
            @Override
            public InputStream openStream() {
                try {
                    return file.openInput();
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }

            @Override
            public long contentLength() {
                return length;
            }

            @Override
            public void close() {
                file.close();
            }
        };
    }
}
