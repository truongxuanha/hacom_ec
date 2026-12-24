package vn.oks.media.application;

/** A picture that is not ready although it was tried. */
public record SourceProblem(String url, boolean rejected, int attempts, String reason) {}
