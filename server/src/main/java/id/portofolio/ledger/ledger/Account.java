package id.portofolio.ledger.ledger;

public record Account(
        long id, String code, String name, Type type, Long userId, long balance, boolean allowNegative, Long maxBalance) {

    public static final String GATEWAY_CASH = "kas:gateway";

    public enum Type {
        /** Bertambah di debit. Contoh: kas yang dipegang payment gateway. */
        ASET,
        /** Bertambah di kredit. Saldo dompet pengguna adalah utang platform kepada penggunanya. */
        KEWAJIBAN
    }

    /** Perubahan saldo kalau akun ini didebit atau dikredit sebesar {@code amount}. */
    public long delta(Side side, long amount) {
        boolean increases = (type == Type.ASET) == (side == Side.D);
        return increases ? amount : -amount;
    }
}
