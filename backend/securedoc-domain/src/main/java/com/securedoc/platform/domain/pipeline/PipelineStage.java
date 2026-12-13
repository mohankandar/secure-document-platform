package com.securedoc.platform.domain.pipeline;

/**
 * The stages of the staged pipeline (design: docs/work/staged-pipeline-design.md, section 3). All are in use since
 * task 0121 (staged only).
 */
public enum PipelineStage {
    TEXT,
    FIND,
    /** Task 0064: one routed page read by the vision model, alongside FIND. */
    VISION,
    /** Task 0336: one document's items for a person asked of the clerk, after its search is gathered (switch, off by default). */
    CLERK,
    REDACT,
    /** The full case to one destination. */
    EXPORT,
    /** One split (derived) document to one destination. */
    SPLIT_EXPORT,
    /** Task 0312: a cycle's splits whose rule also sends to the document store, to the case's main destination. */
    SPLIT_STORE_EXPORT;

    public boolean isExport() {
        return this == EXPORT || this == SPLIT_EXPORT || this == SPLIT_STORE_EXPORT;
    }
}
