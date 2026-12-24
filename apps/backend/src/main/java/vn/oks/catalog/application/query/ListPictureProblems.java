package vn.oks.catalog.application.query;

import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.application.PictureProblem;
import vn.oks.catalog.application.PictureProblem.ProductWithPicture;
import vn.oks.catalog.application.port.out.ProductPages;
import vn.oks.media.PictureLibrary;
import vn.oks.media.PictureLibrary.Problem;

/** The pictures somebody has to look after, with the products to replace them in. */
@Service
public class ListPictureProblems {

    private final PictureLibrary pictures;
    private final ProductPages pages;

    public ListPictureProblems(PictureLibrary pictures, ProductPages pages) {
        this.pictures = pictures;
        this.pages = pages;
    }

    /** In the order of their addresses, without those no page has any more. */
    @PreAuthorize("hasAuthority('catalog:read')")
    @Transactional(readOnly = true)
    public List<PictureProblem> execute() {
        List<Problem> problems = pictures.problems();
        Map<String, List<ProductWithPicture>> products =
                pages.findByPictures(problems.stream().map(Problem::sourceUrl).toList());
        return problems.stream()
                .filter(problem -> products.containsKey(problem.sourceUrl()))
                .map(problem -> new PictureProblem(
                        problem.sourceUrl(),
                        problem.rejected(),
                        problem.attempts(),
                        problem.reason(),
                        products.getOrDefault(problem.sourceUrl(), List.of())))
                .toList();
    }
}
