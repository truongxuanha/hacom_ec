package vn.oks.delivery.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.json.JsonTest;
import tools.jackson.databind.json.JsonMapper;

/** The form jobs are stored in, read by the mapper of the application. */
@JsonTest
class RefreshPagesJobTests {

    @Autowired
    private JsonMapper json;

    /** Written by hand, not by the class of today: jobs like this wait in the queue while the application is deployed. */
    @Test
    void aJobOfThePreviousVersionIsRead() {
        RefreshPagesJob job =
                json.readValue("{\"tags\":[\"product:1\",\"slug:a\"],\"slugs\":[\"a\"]}", RefreshPagesJob.class);

        assertThat(job).isEqualTo(new RefreshPagesJob(List.of("product:1", "slug:a"), List.of("a"), List.of()));
        assertThat(job.pages()).containsExactly(PagePath.ofSlug("a"));
    }

    /** The other way round while instances of two versions run: the older one does not stumble over a member it does not know. */
    @Test
    void aMemberOfALaterVersionIsPassedOver() {
        assertThat(json.readValue("{\"tags\":[],\"slugs\":[\"a\"],\"paths\":[],\"later\":1}", RefreshPagesJob.class))
                .isEqualTo(new RefreshPagesJob(List.of(), List.of("a"), List.of()));
    }

    @Test
    void aJobIsStoredWithItsMembersOnlyAndReadBack() {
        RefreshPagesJob job = new RefreshPagesJob(List.of("products"), List.of("a"), List.of("/collections/all"));

        String stored = json.writeValueAsString(job);

        assertThat(json.readTree(stored).propertyNames()).containsExactlyInAnyOrder("tags", "slugs", "paths");
        assertThat(json.readValue(stored, RefreshPagesJob.class)).isEqualTo(job);
    }
}
