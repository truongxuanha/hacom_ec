package vn.oks.media.domain;

/** What became of an address a picture is to be taken from. */
public enum SourceStatus {
    /** To be fetched, for the first time or again. */
    PENDING,
    READY,
    /** It will not work, however often it is tried. */
    REJECTED
}
