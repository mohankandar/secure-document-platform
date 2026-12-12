package com.securedoc.platform.application.port.out;

import com.securedoc.platform.application.trial.TrialReportContent;

/** Task 0303 (R7): draws the trial report. Built in memory, never stored. */
public interface TrialReportPdfPort {

    byte[] render(TrialReportContent content);
}
