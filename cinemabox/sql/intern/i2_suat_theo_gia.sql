-- I2. Suất chiếu giá từ 90.000 đến 110.000 còn ghế (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;
select *
from showtimes
where price between 90000 and 110000 and avaiable_seats > 0;