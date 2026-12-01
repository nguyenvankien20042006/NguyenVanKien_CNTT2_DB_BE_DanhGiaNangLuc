-- I1. Phim chính kịch, hài dài từ 100 phút (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;
select *
from movies
where gerne in ('DRAMA', COMEDY)
and duration_min >= 100;