package vn.oks.media;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.oks.media.domain.Asset;
import vn.oks.media.domain.ContentHash;

/** The tables of the media module, as a test finds and leaves them. */
public class MediaTestData {

    private static final String JOBS = "from jobrunr.jobrunr_jobs where jobasjson like '%ProcessPicturesJob%'";

    private final JdbcTemplate jdbc;
    private final SettableClock clock;

    MediaTestData(JdbcTemplate jdbc, SettableClock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Also the jobs, which a job server of another test class would run otherwise. */
    public void clear() {
        jdbc.update("delete from media.unannounced");
        jdbc.update("delete from media.sources");
        jdbc.update("delete from media.assets");
        jdbc.update("delete " + JOBS);
        clock.reset();
    }

    public int count(String table) {
        return number("select count(*) from media." + table);
    }

    public int jobs() {
        return number("select count(*) " + JOBS);
    }

    private int number(String sql) {
        Integer value = jdbc.queryForObject(sql, Integer.class);
        return value == null ? 0 : value;
    }

    /** @param digit makes one content differ from another */
    public static Asset asset(char digit) {
        return new Asset(new ContentHash(String.valueOf(digit).repeat(64)), 300, 200, List.of(160, 300), 300);
    }
}
