package vn.oks.platform.jobs;

import static java.util.function.Function.identity;
import static java.util.stream.Collectors.toUnmodifiableMap;

import java.util.List;
import java.util.Map;
import org.jobrunr.jobs.lambdas.JobRequestHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.shared.jobs.BackgroundJob;
import vn.oks.shared.jobs.BackgroundJobHandler;

/**
 * Reads the job back and gives it to the handler of its type.
 * <p>
 * Public, as is its request, because JobRunr calls {@code run} by reflection and does not override access checks. The
 * package stays internal to the module.
 */
@Component
public class DispatchJobRequestHandler implements JobRequestHandler<DispatchJobRequest> {

    private final Map<String, BackgroundJobHandler<?>> handlers;
    private final JsonMapper json;

    DispatchJobRequestHandler(List<BackgroundJobHandler<?>> handlers, JsonMapper json) {
        // Two handlers for one job type stop the application here.
        this.handlers = handlers.stream()
                .collect(toUnmodifiableMap(handler -> handler.jobType().getName(), identity()));
        this.json = json;
    }

    @Override
    public void run(DispatchJobRequest request) throws Exception {
        BackgroundJobHandler<?> handler = handlers.get(request.jobType());
        if (handler == null) {
            throw new IllegalStateException("No BackgroundJobHandler for job type " + request.jobType());
        }
        dispatch(handler, request.payload());
    }

    private <T extends BackgroundJob> void dispatch(BackgroundJobHandler<T> handler, String payload) throws Exception {
        handler.handle(json.readValue(payload, handler.jobType()));
    }
}
