package vn.oks.catalog.application.query;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.application.ProductForEdit;
import vn.oks.catalog.application.port.out.ProductRepository;
import vn.oks.catalog.domain.ProductId;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/** A product for the admin, published or not. */
@Service
public class GetProductForEdit {

    private final ProductRepository products;

    public GetProductForEdit(ProductRepository products) {
        this.products = products;
    }

    /** @throws DomainException {@link PlatformErrorCode#NOT_FOUND} when there is no such product */
    @PreAuthorize("hasAuthority('catalog:read')")
    @Transactional(readOnly = true)
    public ProductForEdit execute(ProductId id) {
        return products.findById(id)
                .map(ProductForEdit::of)
                .orElseThrow(
                        () -> new DomainException(PlatformErrorCode.NOT_FOUND, "There is no product with this id."));
    }
}
