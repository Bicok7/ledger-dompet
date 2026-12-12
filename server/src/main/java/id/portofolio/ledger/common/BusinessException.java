package id.portofolio.ledger.common;

import org.springframework.http.HttpStatus;

/**
 * Penolakan yang wajar terjadi (saldo kurang, penerima tidak ada), bukan bug.
 * Pesannya ditulis untuk pengguna dan aman ditampilkan apa adanya.
 *
 * @param code kode stabil untuk klien API, misalnya {@code insufficient_balance}
 */
public class BusinessException extends RuntimeException {

    private final String code;
    private final HttpStatus status;

    public BusinessException(String code, HttpStatus status, String message) {
        super(message, null, false, false);
        this.code = code;
        this.status = status;
    }

    public String code() {
        return code;
    }

    public HttpStatus status() {
        return status;
    }
}
