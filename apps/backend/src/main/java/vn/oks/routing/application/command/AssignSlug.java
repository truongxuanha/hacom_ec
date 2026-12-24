package vn.oks.routing.application.command;

import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.routing.EntityRef;
import vn.oks.routing.SlugRegistry;
import vn.oks.routing.application.port.out.SlugStore;
import vn.oks.routing.domain.Slug;

@Service
class AssignSlug implements SlugRegistry {

    private final SlugStore slugs;

    AssignSlug(SlugStore slugs) {
        this.slugs = slugs;
    }

    // The slug and what it leads to are saved together or not at all, so the transaction is always the caller's.
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public SlugChange assign(EntityRef entity, String slug, boolean visible) {
        return slugs.assign(entity, new Slug(slug), visible);
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> slugsOf(EntityRef entity) {
        return slugs.slugsOf(entity);
    }
}
