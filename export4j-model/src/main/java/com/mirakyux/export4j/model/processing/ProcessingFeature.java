// SPDX-License-Identifier: Apache-2.0
package com.mirakyux.export4j.model.processing;

/** A feature that a processing policy can select. Adapters define their supported features
 * as enums. The stable name is shared by policy rules and serialized diagnostics. */
public interface ProcessingFeature {
    /** Returns the nonblank, case-sensitive identifier reported by the adapter. */
    String name();
}
