package vn.oks.catalog.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import vn.oks.catalog.application.port.out.ProductPageProjector;
import vn.oks.catalog.application.port.out.ProductRepository;
import vn.oks.catalog.domain.ProductId;

/** What is tried when pages cannot be built. Two groups of a hundred products and one of thirty. */
@ExtendWith(OutputCaptureExtension.class)
class RebuildAllPagesFailureTests {

    private final List<ProductId> products =
            IntStream.range(0, 230).mapToObj(i -> ProductId.newId()).toList();
    private final List<List<ProductId>> tried = new ArrayList<>();
    private final Set<ProductId> built = new HashSet<>();
    private final Transactions transactions = new Transactions();
    private Predicate<List<ProductId>> fails = ids -> false;
    private RebuildAllPages rebuildAllPages;

    @BeforeEach
    void aCatalog() {
        ProductRepository repository = mock();
        when(repository.findPublished(any(), anyInt())).thenAnswer(call -> {
            int start = products.indexOf(call.<ProductId>getArgument(0)) + 1;
            return products.subList(start, Math.min(start + call.<Integer>getArgument(1), products.size()));
        });
        ProductPageProjector projector = mock();
        when(projector.rebuild(any())).thenAnswer(call -> {
            List<ProductId> ids = List.copyOf(call.getArgument(0));
            tried.add(ids);
            if (fails.test(ids)) {
                throw new IllegalStateException("cannot be built");
            }
            built.addAll(ids);
            return List.of();
        });
        rebuildAllPages = new RebuildAllPages(repository, projector, event -> {}, transactions);
    }

    @Test
    void onlyTheBadProductsAreLeftOut(CapturedOutput output) {
        List<ProductId> bad = List.of(products.get(3), products.get(50), products.get(210));
        fails = ids -> ids.stream().anyMatch(bad::contains);

        assertThatThrownBy(rebuildAllPages::execute)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("2 groups");

        assertThat(built).hasSize(227).doesNotContainAnyElementsOf(bad);
        List<String> errors = errors(output);
        assertThat(errors).hasSize(2);
        assertThat(errors.getFirst())
                .contains(id(3), id(50))
                .doesNotContain(id(4))
                .doesNotContain(id(210));
        assertThat(errors.getLast()).contains(id(210));
        assertThat(output).contains("cannot be built");
    }

    @Test
    void aGroupThatSucceedsProductByProductHasNotFailed(CapturedOutput output) {
        fails = ids -> ids.size() == 100;

        assertThatCode(rebuildAllPages::execute).doesNotThrowAnyException();

        assertThat(built).hasSize(230);
        assertThat(errors(output)).isEmpty();
    }

    @Test
    void aGroupOfBadProductsDoesNotStopTheNext(CapturedOutput output) {
        Set<ProductId> bad = Set.copyOf(products.subList(0, 100));
        fails = ids -> ids.stream().anyMatch(bad::contains);

        assertThatThrownBy(rebuildAllPages::execute).hasMessageContaining("1 group");

        assertThat(built).containsExactlyInAnyOrderElementsOf(products.subList(100, 230));
        assertThat(tried).hasSize(1 + 20 + 2);
        assertThat(errors(output)).singleElement().asString().contains(id(0), id(99));
    }

    @Test
    void itIsGivenUpWhenNothingSucceeds() {
        fails = ids -> true;

        assertThatThrownBy(rebuildAllPages::execute)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("given up");

        assertThat(tried).hasSize(2 * (1 + 20));
    }

    @Test
    void withoutADatabaseNothingElseIsTried() {
        transactions.down = true;

        assertThatThrownBy(rebuildAllPages::execute).isInstanceOf(CannotCreateTransactionException.class);

        assertThat(transactions.asked).isOne();
    }

    /** The statement that was running fails first, and only then there is no connection any more. */
    @Test
    void aDatabaseThatGoesDownInAGroupEndsIt() {
        fails = ids -> {
            transactions.down = true;
            return true;
        };

        assertThatThrownBy(rebuildAllPages::execute).isInstanceOf(CannotCreateTransactionException.class);

        assertThat(transactions.asked).isEqualTo(2);
    }

    private String id(int index) {
        return products.get(index).value().toString();
    }

    private static List<String> errors(CapturedOutput output) {
        return Stream.of(output.getAll().split("\n"))
                .filter(line -> line.contains("ERROR"))
                .toList();
    }

    private static final class Transactions extends AbstractPlatformTransactionManager {

        private boolean down;
        private int asked;

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            asked++;
            if (down) {
                throw new CannotCreateTransactionException("no connection");
            }
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {}

        @Override
        protected void doRollback(DefaultTransactionStatus status) {}
    }
}
