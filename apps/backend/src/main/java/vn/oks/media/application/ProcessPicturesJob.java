package vn.oks.media.application;

import vn.oks.shared.jobs.BackgroundJob;

/** Works through the queue of pictures. Which ones is up to the queue, so one job is enough for any number of them. */
public record ProcessPicturesJob() implements BackgroundJob {}
