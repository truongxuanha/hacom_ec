package vn.oks.catalog.application;

import vn.oks.shared.jobs.BackgroundJob;

/** Builds the page of every product again and records its pictures, those of drafts included. */
public record RebuildPagesJob() implements BackgroundJob {}
