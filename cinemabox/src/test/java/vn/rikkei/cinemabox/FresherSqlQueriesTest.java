package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class FresherSqlQueriesTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void f2DoanhThuTheoPhong_dungSoLieuTenCotVaPhongChuaCoVe() throws Exception {
        // Thêm phòng mới chưa có suất chiếu nào để kiểm tra LEFT JOIN và COALESCE(..., 0)
        jdbcTemplate.update("INSERT INTO rooms (name, total_seats) VALUES ('Phòng Trống', 50)");

        String sql = Files.readString(Path.of("sql/fresher/f2_doanh_thu_theo_phong.sql"));
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql);

        assertEquals(5, rows.size());

        // Kiểm tra đúng tên cột (H2 trả về uppercase hoặc theo alias)
        Map<String, Object> first = rows.get(0);
        assertTrue(first.keySet().stream().anyMatch(k -> k.equalsIgnoreCase("room_name")));
        assertTrue(first.keySet().stream().anyMatch(k -> k.equalsIgnoreCase("so_suat")));
        assertTrue(first.keySet().stream().anyMatch(k -> k.equalsIgnoreCase("doanh_thu")));

        // Phòng Trống phải đứng cuối với so_suat = 0, doanh_thu = 0 (không NULL)
        Map<String, Object> emptyRoom = rows.get(rows.size() - 1);
        assertEquals("Phòng Trống", emptyRoom.get("ROOM_NAME"));
        assertEquals(0L, ((Number) emptyRoom.get("SO_SUAT")).longValue());
        assertNotNull(emptyRoom.get("DOANH_THU"));
        assertEquals(0L, ((Number) emptyRoom.get("DOANH_THU")).longValue());

        // Phòng 1 trong data.sql có 4 suất (id=2,6,9,13); tổng vé CONFIRMED = 550000 (suất 6) = 550000
        // Phòng IMAX (id=4) có 4 suất (id=1,4,11,14); vé CONFIRMED: 216000+480000+324000+234000 = 1254000
        assertEquals("Phòng IMAX", first.get("ROOM_NAME"));
        assertEquals(4L, ((Number) first.get("SO_SUAT")).longValue());
        assertEquals(1_254_000L, ((Number) first.get("DOANH_THU")).longValue());
    }

    @Test
    void f3PhimBanChay_dungTapPhimSoLieuVaSapXep() throws Exception {
        String sql = Files.readString(Path.of("sql/fresher/f3_phim_ban_chay.sql"));
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql);

        // Kiểm tra cột
        assertFalse(rows.isEmpty());
        Map<String, Object> first = rows.get(0);
        assertTrue(first.keySet().stream().anyMatch(k -> k.equalsIgnoreCase("title")));
        assertTrue(first.keySet().stream().anyMatch(k -> k.equalsIgnoreCase("so_luot_dat")));
        assertTrue(first.keySet().stream().anyMatch(k -> k.equalsIgnoreCase("tong_ve")));

        // Mỗi phim trong kết quả phải có so_luot_dat >= 2 và sắp xếp tong_ve giảm dần
        long prevTongVe = Long.MAX_VALUE;
        for (Map<String, Object> row : rows) {
            long soLuotDat = ((Number) row.get("SO_LUOT_DAT")).longValue();
            long tongVe = ((Number) row.get("TONG_VE")).longValue();
            assertTrue(soLuotDat >= 2);
            assertTrue(tongVe <= prevTongVe);
            prevTongVe = tongVe;
        }

        // Trong data.sql: Biệt Đội Sấm Sét có 3 lượt CONFIRMED (2+4+3 = 9 vé)
        assertEquals("Biệt Đội Sấm Sét", first.get("TITLE"));
        assertEquals(3L, ((Number) first.get("SO_LUOT_DAT")).longValue());
        assertEquals(9L, ((Number) first.get("TONG_VE")).longValue());
    }
}
