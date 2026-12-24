package vn.oks.media.application.command;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.media.Picture;
import vn.oks.media.PictureLibrary;
import vn.oks.media.application.ProcessPicturesJob;
import vn.oks.media.application.port.out.PictureQueue;
import vn.oks.shared.jobs.BackgroundJobs;

/** Any process may do this, whether or not it can fetch pictures: the worker that runs the job does. */
@Service
class RegisterPictures implements PictureLibrary {

    private final PictureQueue queue;
    private final BackgroundJobs jobs;
    private final PictureAddresses addresses;

    RegisterPictures(PictureQueue queue, BackgroundJobs jobs, PictureAddresses addresses) {
        this.queue = queue;
        this.jobs = jobs;
        this.addresses = addresses;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, Picture> pictures(Collection<String> sourceUrls) {
        if (!queue.register(sourceUrls).isEmpty()) {
            jobs.enqueue(new ProcessPicturesJob());
        }
        if (!addresses.configured()) {
            return Map.of();
        }
        return queue.ready(sourceUrls).entrySet().stream()
                .collect(Collectors.toUnmodifiableMap(
                        Map.Entry::getKey, entry -> addresses.pictureOf(entry.getValue())));
    }

    @Override
    public List<Problem> problems() {
        return queue.problems().stream()
                .map(problem -> new Problem(problem.url(), problem.rejected(), problem.attempts(), problem.reason()))
                .toList();
    }
}
