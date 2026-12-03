// SPDX-License-Identifier: Apache-2.0
package com.mirakyux.export4j.adapter.web;

import com.mirakyux.export4j.model.processing.ProcessingFeature;

/** Policy keys reported when importing HTML, CSS or Markdown. Each enum name is also
 * the stable identifier in a processing report. */
public enum ImportFeature implements ProcessingFeature {
    /** An invalid HTML list can be flattened to a paragraph. */
    LIST_STRUCTURE,
    /** A Markdown list item has unsupported child blocks. */
    LIST_ITEM_STRUCTURE,
    LIST_MARKER, NUMBERING_START, TASK_LIST,

    /** An invalid HTML table can be flattened to a paragraph. */
    TABLE_STRUCTURE,
    TABLE_BORDERS, TABLE_CELL_CONTAINER, TABLE_COLUMNS, TABLE_HEADER_PARAGRAPH, TABLE_HEADER_ROLE,

    /** A referenced image has no registered image or vector resource. */
    IMAGE_RESOURCE,
    IMAGE_TITLE, LINK_TITLE, RELATIVE_LINK,

    /** The HTML parser repaired the source. Only precisely located repairs can be accepted. */
    HTML_REPAIR,
    HTML_ATTRIBUTE, HTML_ELEMENT, HTML_METADATA, INLINE_ELEMENT, CONTAINER_GEOMETRY,
    HIDDEN_CONTENT, SOURCE_ANCHOR,

    /** A CSS value cannot be represented, for example a zero image width. */
    CSS_VALUE,
    CSS_CONTEXT, CSS_DECLARATION, CSS_FONT_FAMILY, CSS_LAYOUT, CSS_LAYOUT_LEAF,
    CSS_PAGINATION_CONTEXT, CSS_PROPERTY, CSS_RULE, CSS_SELECTOR, CSS_SPACING,

    BLOCK_QUOTE, RAW_HTML, THEMATIC_BREAK, UNSUPPORTED_NODE
}
