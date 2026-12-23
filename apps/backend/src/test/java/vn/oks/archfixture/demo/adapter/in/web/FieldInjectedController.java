package vn.oks.archfixture.demo.adapter.in.web;

import org.springframework.beans.factory.annotation.Autowired;
import vn.oks.archfixture.demo.application.GoodUseCase;

/**
 * Violates {@code NO_FIELD_INJECTION}: the dependency is injected into a field.
 */
public class FieldInjectedController {

    @Autowired
    GoodUseCase useCase;
}
