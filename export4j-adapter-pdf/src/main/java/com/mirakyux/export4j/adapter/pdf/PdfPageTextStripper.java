// SPDX-License-Identifier: Apache-2.0
package com.mirakyux.export4j.adapter.pdf;

import java.io.IOException;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageTree;
import org.apache.pdfbox.text.PDFTextStripper;

/** Runs PDFBox's normal text extraction lifecycle on a page already selected by the caller. */
abstract class PdfPageTextStripper extends PDFTextStripper {
    private final PDPage page;

    PdfPageTextStripper(PDPage page) { this.page = page; }

    @Override protected final void processPages(PDPageTree pages) throws IOException {
        if (page.hasContents()) { processPage(page); }
    }
}
