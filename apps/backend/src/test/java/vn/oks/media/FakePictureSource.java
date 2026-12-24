package vn.oks.media;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.context.annotation.Primary;
import vn.oks.media.application.RejectedPicture;
import vn.oks.media.application.port.out.PictureSource;

/** Has the files a test gives it, and otherwise no picture. Reset it before each test. */
@Primary
public class FakePictureSource implements PictureSource {

    /** What happens when an address is asked for. */
    public interface Answer {
        byte[] file() throws IOException;
    }

    private final Map<String, Answer> answers = new ConcurrentHashMap<>();
    private final List<String> asked = new CopyOnWriteArrayList<>();
    private volatile boolean configured = true;

    public void reset() {
        answers.clear();
        asked.clear();
        configured = true;
    }

    public void put(String address, Answer answer) {
        answers.put(address, answer);
    }

    /** Every address that was asked for, in this order. */
    public List<String> asked() {
        return List.copyOf(asked);
    }

    public void setConfigured(boolean configured) {
        this.configured = configured;
    }

    @Override
    public boolean configured() {
        return configured;
    }

    @Override
    public byte[] fetch(String address) throws IOException {
        asked.add(address);
        Answer answer = answers.get(address);
        if (answer == null) {
            throw new RejectedPicture("There is no picture at this address (status 404)");
        }
        return answer.file();
    }
}
