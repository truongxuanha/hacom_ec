package vn.oks.platform.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.shared.jobs.BackgroundJob;
import vn.oks.shared.jobs.BackgroundJobHandler;

class DispatchJobRequestHandlerTests {

    record Empty() implements BackgroundJob {}

    private static final class EmptyHandler implements BackgroundJobHandler<Empty> {

        private final List<Empty> handled = new ArrayList<>();

        @Override
        public Class<Empty> jobType() {
            return Empty.class;
        }

        @Override
        public void handle(Empty job) {
            handled.add(job);
        }
    }

    private final JsonMapper json = JsonMapper.builder().build();
    private final EmptyHandler handler = new EmptyHandler();

    /** A job without components, like the idempotency cleanup, survives the way to JSON and back. */
    @Test
    void passesTheJobToTheHandlerOfItsType() throws Exception {
        var dispatch = new DispatchJobRequestHandler(List.of(handler), json);

        dispatch.run(new DispatchJobRequest(Empty.class.getName(), json.writeValueAsString(new Empty())));

        assertThat(handler.handled).containsExactly(new Empty());
    }

    @Test
    void failsTheJobWhenNoHandlerKnowsItsType() {
        var dispatch = new DispatchJobRequestHandler(List.of(handler), json);

        assertThatThrownBy(() -> dispatch.run(new DispatchJobRequest("vn.oks.Gone", "{}")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("vn.oks.Gone");
    }
}
