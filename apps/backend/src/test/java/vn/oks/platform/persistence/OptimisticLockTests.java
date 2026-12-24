package vn.oks.platform.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

class OptimisticLockTests {

    @Test
    void anUpdateThatFoundItsRowPasses() {
        assertThatCode(() -> OptimisticLock.requireUpdated(1, "product")).doesNotThrowAnyException();
    }

    @Test
    void anUpdateThatFoundNoRowIsAConflict() {
        assertConflict(() -> OptimisticLock.requireUpdated(0, "product"), "product");
    }

    @Test
    void theVersionThatWasReadPasses() {
        assertThatCode(() -> OptimisticLock.requireSameVersion(3, 3, "category"))
                .doesNotThrowAnyException();
    }

    @Test
    void anyOtherVersionIsAConflict() {
        assertConflict(() -> OptimisticLock.requireSameVersion(3, 2, "category"), "category");
        assertConflict(() -> OptimisticLock.requireSameVersion(3, 4, "category"), "category");
    }

    private static void assertConflict(ThrowingCallable check, String what) {
        assertThatThrownBy(check)
                .isInstanceOfSatisfying(
                        DomainException.class,
                        conflict -> assertThat(conflict.errorCode()).isEqualTo(PlatformErrorCode.PRECONDITION_FAILED))
                .hasMessage("The " + what + " was changed in the meantime; read it again");
    }
}
