package vn.oks.fixtures;

import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import vn.oks.shared.web.PublicEndpointContributor;

/** Opens the public fixtures to {@code POST}, the way a business module opens its own endpoints. */
@Profile("fixtures")
@Component
public class FixturePublicEndpoints implements PublicEndpointContributor {

    @Override
    public List<String> publicPostPatterns() {
        return List.of("/api/v1/_fixtures/**");
    }
}
