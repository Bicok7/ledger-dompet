package id.portofolio.ledger.reconciliation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Membandingkan catatan gateway dengan buku besar untuk satu tanggal. Fungsi murni, tanpa database. */
public final class Reconciler {

    private Reconciler() {}

    public record Record(String orderId, long amount) {}

    public enum Kind {
        /** Lunas di gateway, belum masuk buku. Biasanya webhook yang tidak sampai. */
        TIDAK_ADA_DI_BUKU,
        /** Ada di buku, tapi gateway tidak melaporkannya lunas di tanggal itu. Harus dicek manusia. */
        TIDAK_ADA_DI_GATEWAY,
        NOMINAL_BEDA
    }

    public record Difference(String orderId, Kind kind, Long gatewayAmount, Long ledgerAmount) {}

    public record Result(int matched, List<Difference> differences) {}

    public static Result compare(List<Record> gateway, List<Record> ledger) {
        Map<String, Long> fromGateway = index(gateway);
        Map<String, Long> fromLedger = index(ledger);
        int matched = 0;
        List<Difference> differences = new ArrayList<>();

        for (var g : fromGateway.entrySet()) {
            Long inLedger = fromLedger.get(g.getKey());
            if (inLedger == null) {
                differences.add(new Difference(g.getKey(), Kind.TIDAK_ADA_DI_BUKU, g.getValue(), null));
            } else if (!inLedger.equals(g.getValue())) {
                differences.add(new Difference(g.getKey(), Kind.NOMINAL_BEDA, g.getValue(), inLedger));
            } else {
                matched++;
            }
        }
        for (var l : fromLedger.entrySet()) {
            if (!fromGateway.containsKey(l.getKey())) {
                differences.add(new Difference(l.getKey(), Kind.TIDAK_ADA_DI_GATEWAY, null, l.getValue()));
            }
        }
        differences.sort(Comparator.comparing(Difference::kind).thenComparing(Difference::orderId));
        return new Result(matched, differences);
    }

    /** Order yang muncul dua kali di satu sisi dijumlahkan, supaya duplikat terlihat sebagai nominal beda. */
    private static Map<String, Long> index(List<Record> records) {
        Map<String, Long> map = new LinkedHashMap<>();
        for (Record r : records) map.merge(r.orderId(), r.amount(), Long::sum);
        return map;
    }
}
