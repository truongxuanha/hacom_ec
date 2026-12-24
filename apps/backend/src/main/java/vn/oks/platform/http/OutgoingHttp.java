package vn.oks.platform.http;

import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.StreamUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** What requests to other systems have in common. */
public final class OutgoingHttp {

    private OutgoingHttp() {}

    /** A client that follows no redirect: one would carry a key to another address, or pass for the answer asked for. */
    public static RestClient client(Duration connectTimeout, Duration readTimeout) {
        return client(connections(connectTimeout), readTimeout);
    }

    /**
     * The same, for a caller whose time limit changes from one request to the next: this costs next to nothing.
     *
     * @param connections from {@link #connections}
     */
    public static RestClient client(HttpClient connections, Duration readTimeout) {
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(connections);
        requests.setReadTimeout(readTimeout);
        return RestClient.builder().requestFactory(requests).build();
    }

    /** What clients with different time limits can share. It follows no redirect either. */
    public static HttpClient connections(Duration connectTimeout) {
        return HttpClient.newBuilder()
                // Without this it offers an upgrade to HTTP/2 over plain HTTP, which a Node server can take for a
                // WebSocket.
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(connectTimeout)
                .build();
    }

    /** The status, once the whole answer has arrived. Its body may repeat what was sent, so nobody gets to see it. */
    public static int status(ClientHttpResponse response) throws IOException {
        int status = response.getStatusCode().value();
        StreamUtils.drain(response.getBody());
        return status;
    }

    /**
     * Why there was no answer, as the name of the cause. Its message may quote what came back, so neither that nor the
     * exception is passed on: JobRunr keeps both and shows them in its dashboard.
     */
    public static String reason(RestClientException failure) {
        return "no answer (" + failure.getMostSpecificCause().getClass().getSimpleName() + ")";
    }
}
