package com.smarttesting.agent;

import java.time.Instant;

/** agent 上报给平台的作业事件（STARTED / EXITED / START_FAILED） */
public final class JobEvent {
    public final String type;
    public final Integer exitCode;
    public final String startedAt;
    public final String finishedAt;
    public final Boolean cancelled;
    public final Boolean timedOut;
    public final String error;
    public final String logsTail;

    private JobEvent(String type, Integer exitCode, String startedAt, String finishedAt,
                     Boolean cancelled, Boolean timedOut, String error, String logsTail) {
        this.type = type;
        this.exitCode = exitCode;
        this.startedAt = startedAt;
        this.finishedAt = finishedAt;
        this.cancelled = cancelled;
        this.timedOut = timedOut;
        this.error = error;
        this.logsTail = logsTail;
    }

    public static JobEvent started(String startedAt) {
        return new JobEvent("STARTED", null, startedAt, null, null, null, null, null);
    }

    public static JobEvent startFailed(String error) {
        return new JobEvent("START_FAILED", null, null, null, null, null, error, null);
    }

    public static JobEvent exited(Integer exitCode, String startedAt, boolean cancelled, boolean timedOut, String logsTail) {
        return new JobEvent("EXITED", exitCode, startedAt, Instant.now().toString(), cancelled, timedOut, null, logsTail);
    }
}
