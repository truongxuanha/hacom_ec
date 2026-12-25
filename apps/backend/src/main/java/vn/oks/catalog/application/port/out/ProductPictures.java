package vn.oks.catalog.application.port.out;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import vn.oks.catalog.application.PictureProblem.ProductWithPicture;

/** Which products use a picture, drafts included. Kept up to date by {@link ProductPageProjector}. */
public interface ProductPictures {

    /**
     * The products that have one of these pictures, in the gallery or in the description, by the address the picture was taken
     * from and in the order of their names. An address that no product has is not in the answer.
     */
    Map<String, List<ProductWithPicture>> findProducts(Collection<String> pictureUrls);
}
