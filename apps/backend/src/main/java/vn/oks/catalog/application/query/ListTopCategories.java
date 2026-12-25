package vn.oks.catalog.application.query;

import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.application.CategoryPageView.CategoryLinkView;
import vn.oks.catalog.application.port.out.CategoryPages;

/** The categories that are inside no other, empty ones included. */
@Service
public class ListTopCategories {

    private final CategoryPages pages;

    public ListTopCategories(CategoryPages pages) {
        this.pages = pages;
    }

    @Transactional(readOnly = true)
    public List<CategoryLinkView> execute() {
        return pages.findTop();
    }
}
