package vn.oks.catalog.application;

import vn.oks.shared.jobs.BackgroundJob;

/** Builds the page of every published product again. */
public record RebuildPagesJob() implements BackgroundJob {}
