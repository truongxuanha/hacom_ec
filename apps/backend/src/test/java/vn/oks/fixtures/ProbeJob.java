package vn.oks.fixtures;

import vn.oks.shared.jobs.BackgroundJob;

/** A job whose only effect is a row that carries its marker. */
public record ProbeJob(String marker) implements BackgroundJob {}
