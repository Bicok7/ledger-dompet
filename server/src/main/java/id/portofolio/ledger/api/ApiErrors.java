package id.portofolio.ledger.api;

import id.portofolio.ledger.common.BusinessException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Semua error API berbentuk problem+json dengan {@code code} yang stabil untuk program
 * dan {@code detail} berbahasa Indonesia yang aman ditampilkan apa adanya ke pengguna.
 */
@RestControllerAdvice(basePackageClasses = ApiErrors.class)
class ApiErrors {

    /** Isian form tidak valid. {@code errors} memetakan nama field ke pesannya. */
    static final class InvalidInput extends RuntimeException {
        final Map<String, String> errors;

        InvalidInput(Map<String, String> errors) {
            super("Periksa lagi isian yang ditandai.", null, false, false);
            this.errors = errors;
        }
    }

    static ProblemDetail problem(HttpStatus status, String code, String detail) {
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return problem;
    }

    @ExceptionHandler(BusinessException.class)
    ResponseEntity<ProblemDetail> business(BusinessException e) {
        return ResponseEntity.status(e.status()).body(problem(e.status(), e.code(), e.getMessage()));
    }

    @ExceptionHandler(InvalidInput.class)
    ResponseEntity<ProblemDetail> invalid(InvalidInput e) {
        var problem = problem(HttpStatus.BAD_REQUEST, "invalid_input", e.getMessage());
        problem.setProperty("errors", e.errors);
        return ResponseEntity.badRequest().body(problem);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> unreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.badRequest().body(problem(HttpStatus.BAD_REQUEST, "invalid_json", "Body permintaan bukan JSON yang valid."));
    }
}
