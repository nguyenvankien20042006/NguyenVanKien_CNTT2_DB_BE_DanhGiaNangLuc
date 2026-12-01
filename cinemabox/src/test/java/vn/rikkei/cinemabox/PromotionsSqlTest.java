package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
class PromotionsSqlTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void f1Promotions_chayTrenH2CheDoMySql_dayDuRangBuoc() throws Exception {
        String ddl = Files.readString(Path.of("sql/fresher/f1_promotions.sql"));
        jdbcTemplate.execute("DROP TABLE IF EXISTS promotions");
        try {
            jdbcTemplate.execute(ddl);

            // Hop le: movie_id NULL, created_at tu sinh, valid_to == valid_from, discount 1 va 50
            jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) "
                            + "VALUES ('GIAM10', 10, NULL, '2026-12-01', '2026-12-01')");
            jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) "
                            + "VALUES ('MAX50', 50, 1, '2026-12-01', '2026-12-10')");

            Long id1 = jdbcTemplate.queryForObject(
                    "SELECT id FROM promotions WHERE code = 'GIAM10'", Long.class);
            Timestamp createdAt1 = jdbcTemplate.queryForObject(
                    "SELECT created_at FROM promotions WHERE code = 'GIAM10'", Timestamp.class);
            assertEquals(1L, id1);
            assertNotNull(createdAt1);

            // Trung code -> bi chan
            assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) "
                            + "VALUES ('GIAM10', 15, NULL, '2026-12-01', '2026-12-05')"));

            // code > 20 ky tu -> bi chan
            assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) "
                            + "VALUES ('123456789012345678901', 15, NULL, '2026-12-01', '2026-12-05')"));

            // movie_id khong ton tai -> bi chan
            assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) "
                            + "VALUES ('NO_MOVIE', 15, 99999, '2026-12-01', '2026-12-05')"));

            // discount_percent ngoai 1..50 -> bi chan
            assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) "
                            + "VALUES ('D0', 0, NULL, '2026-12-01', '2026-12-05')"));
            assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) "
                            + "VALUES ('D51', 51, NULL, '2026-12-01', '2026-12-05')"));

            // valid_to < valid_from -> bi chan
            assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) "
                            + "VALUES ('BAD_DATE', 10, NULL, '2026-12-10', '2026-12-09')"));

            // Cot bat buoc NULL -> bi chan
            assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) "
                            + "VALUES (NULL, 10, NULL, '2026-12-01', '2026-12-05')"));
            assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to, created_at) "
                            + "VALUES ('NULL_CA', 10, NULL, '2026-12-01', '2026-12-05', NULL)"));
        } finally {
            jdbcTemplate.execute("DROP TABLE IF EXISTS promotions");
        }
    }
}
