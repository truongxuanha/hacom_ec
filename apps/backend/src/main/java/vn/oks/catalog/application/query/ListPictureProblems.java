package vn.oks.catalog.application.query;

import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.application.PictureProblem;
import vn.oks.catalog.application.PictureProblem.ProductWithPicture;
import vn.oks.catalog.application.port.out.ProductPictures;
import vn.oks.media.PictureLibrary;
import vn.oks.media.PictureLibrary.Problem;

/** The pictures somebody has to look after, with the products to replace them in. */
@Service
public class ListPictureProblems {

    private final PictureLibrary pictures;
    private final ProductPictures products;

    public ListPictureProblems(PictureLibrary pictures, ProductPictures products) {
        this.pictures = pictures;
        this.products = products;
    }

    /** In the order of their addresses, without those no product has any more. */
    @PreAuthorize("hasAuthority('catalog:read')")
    @Transactional(readOnly = true)
    public List<PictureProblem> execute() {
        List<Problem> problems = pictures.problems();
        Map<String, List<ProductWithPicture>> users =
                products.findProducts(problems.stream().map(Problem::sourceUrl).toList());
        return problems.stream()
                .filter(problem -> users.containsKey(problem.sourceUrl()))
                .map(problem -> new PictureProblem(
                        problem.sourceUrl(),
                        problem.rejected(),
                        problem.attempts(),
                        problem.reason(),
                        users.getOrDefault(problem.sourceUrl(), List.of())))
                .toList();
    }
}
