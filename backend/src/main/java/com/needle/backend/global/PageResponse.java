package com.needle.backend.global;
import java.util.List;
import org.springframework.http.HttpStatus;
import com.needle.backend.domain.document.DocumentException;
public record PageResponse<T>(List<T> items, int page, int size, long totalElements, long totalPages) {
    public PageResponse(List<T> items, int page, int size, long total) {
        this(items, page, size, total, (total + size - 1) / size);
    }
    public static int offset(int page, int size, String query) {
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE || query.length() > 100)
            throw new DocumentException(HttpStatus.BAD_REQUEST, "INVALID_PAGE", "페이지와 검색어를 확인해주세요.");
        return page * size;
    }
    public static String pattern(String query) {
        return "%" + query.strip().toLowerCase(java.util.Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }
}
