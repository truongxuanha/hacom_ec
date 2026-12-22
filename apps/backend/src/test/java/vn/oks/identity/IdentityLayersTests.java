package vn.oks.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The architecture rules let an empty layer pass, since most modules do not have one yet. This module has them all, so a
 * layer that moved or was renamed must not slip out of the rules unnoticed.
 */
class IdentityLayersTests {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("vn.oks.identity");

    @ParameterizedTest
    @ValueSource(
            strings = {
                "vn.oks.identity.domain",
                "vn.oks.identity.application.command",
                "vn.oks.identity.application.query",
                "vn.oks.identity.application.port.out",
                "vn.oks.identity.adapter.in.web",
                "vn.oks.identity.adapter.in.web.security",
                "vn.oks.identity.adapter.in.startup",
                "vn.oks.identity.adapter.out.persistence",
                "vn.oks.identity.adapter.out.security",
                "vn.oks.identity.adapter.out.valkey",
                "vn.oks.identity.adapter.out.session"
            })
    void layerHasClasses(String layer) {
        assertThat(CLASSES.stream()
                        .filter(type -> !type.getSimpleName().equals("package-info"))
                        .filter(type -> (type.getPackageName() + ".").startsWith(layer + ".")))
                .isNotEmpty();
    }
}
