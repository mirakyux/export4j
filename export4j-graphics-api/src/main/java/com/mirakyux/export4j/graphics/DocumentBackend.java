// SPDX-License-Identifier: Apache-2.0
package com.mirakyux.export4j.graphics;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.Objects;
import com.mirakyux.export4j.model.processing.ProcessingPolicy;
import com.mirakyux.export4j.model.processing.ProcessingReport;

/** Open extension point for output implementations; no specific file-format library types. */
public interface DocumentBackend {
    /**
     * Writes a non-null immutable document to a non-null, caller-owned stream.
     * The stream is never closed. A failed write may leave partial bytes; the caller discards them.
     *
     * @throws IOException if output fails or a backend cannot represent the requested operations
     */
    void write(DisplayDocument document, OutputStream output) throws IOException;

    /** Encodes to a borrowed stream for conversion and reports the actual losses of this encoding.
     * Use the conversion target's format key when resolving policy and reporting diagnostics.
     * Backends with optional lossy representations override this method. The default runs the
     * backend's ordinary writer, whose successful outputs must preserve all supported content.
     */
    default ProcessingReport writeForConversion(DisplayDocument document, OutputStream output,
            String targetFormat, ProcessingPolicy policy) throws IOException {
        Objects.requireNonNull(targetFormat, "targetFormat");
        Objects.requireNonNull(policy, "policy");
        write(document, output);
        return new ProcessingReport(ProcessingReport.Phase.ACTUAL, List.of());
    }

    /** Controlled write; supplied output remains caller-owned even on cancellation or budget exhaustion. */
    default void write(DisplayDocument document, OutputStream output, com.mirakyux.export4j.model.ExecutionOptions options) throws IOException {
        com.mirakyux.export4j.model.ExecutionContext.execute(options, () -> {
            write(document, com.mirakyux.export4j.model.ExecutionContext.output(output));
            return null;
        });
    }
}
