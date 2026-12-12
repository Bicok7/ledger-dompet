package id.portofolio.ledger.common;

/** Format rupiah untuk pesan yang dikirim ke pengguna. Nominal selalu rupiah utuh, tanpa sen. */
public final class Rupiah {

    private static final char NBSP = ' ';
    private static final char MINUS = '−';

    private Rupiah() {}

    /** 1250000 → "Rp 1.250.000" (spasi tidak terputus, supaya "Rp" tidak terpisah baris dari angkanya). */
    public static String format(long amount) {
        return (amount < 0 ? String.valueOf(MINUS) : "") + "Rp" + NBSP + groupThousands(Math.abs(amount));
    }

    private static String groupThousands(long value) {
        String s = Long.toString(value);
        var out = new StringBuilder(s.length() + s.length() / 3);
        int lead = s.length() % 3;
        for (int i = 0; i < s.length(); i++) {
            if (i > 0 && (i - lead) % 3 == 0) out.append('.');
            out.append(s.charAt(i));
        }
        return out.toString();
    }
}
