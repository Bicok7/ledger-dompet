package id.portofolio.ledger.unit;

import static org.assertj.core.api.Assertions.assertThat;

import id.portofolio.ledger.reconciliation.Reconciler;
import id.portofolio.ledger.reconciliation.Reconciler.Difference;
import id.portofolio.ledger.reconciliation.Reconciler.Kind;
import id.portofolio.ledger.reconciliation.Reconciler.Record;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReconcilerTest {

    @Test
    void semuaCocok() {
        var result = Reconciler.compare(
                List.of(new Record("A", 100), new Record("B", 200)),
                List.of(new Record("B", 200), new Record("A", 100)));
        assertThat(result.matched()).isEqualTo(2);
        assertThat(result.differences()).isEmpty();
    }

    @Test
    void menemukanKetigaJenisSelisih() {
        var result = Reconciler.compare(
                List.of(new Record("A", 100), new Record("B", 200), new Record("C", 300)),
                List.of(new Record("A", 100), new Record("C", 350), new Record("D", 400)));
        assertThat(result.matched()).isEqualTo(1);
        assertThat(result.differences()).containsExactly(
                new Difference("B", Kind.TIDAK_ADA_DI_BUKU, 200L, null),
                new Difference("D", Kind.TIDAK_ADA_DI_GATEWAY, null, 400L),
                new Difference("C", Kind.NOMINAL_BEDA, 300L, 350L));
    }

    @Test
    void orderYangTercatatDuaKaliDiBukuTerlihatSebagaiNominalBeda() {
        var result = Reconciler.compare(
                List.of(new Record("A", 100)),
                List.of(new Record("A", 100), new Record("A", 100)));
        assertThat(result.differences()).containsExactly(new Difference("A", Kind.NOMINAL_BEDA, 100L, 200L));
    }

    @Test
    void keduaSisiKosong() {
        var result = Reconciler.compare(List.of(), List.of());
        assertThat(result.matched()).isZero();
        assertThat(result.differences()).isEmpty();
    }
}
