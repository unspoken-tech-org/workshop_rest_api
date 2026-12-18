package com.tproject.workshop.labelscan.extractor;

/** Image quality problems detected during extraction. Never an error: values are left null. */
public enum LabelQualityIssue {
    BLURRY,
    GLARE,
    TOO_DARK,
    CUT_OFF
}
