package vn.oks.media.application;

import java.util.UUID;

/**
 * A picture this worker is to fetch.
 *
 * @param attempts how often it was taken, this time included
 */
public record ClaimedSource(UUID id, String url, int attempts) {}
