-- F2. Doanh thu theo phòng chiếu (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;
select r.name as room_name,
       count(distinct s.id) as so_suat,
       coalesce(sum(b.total_amount), 0) as doanh_thu
from rooms r
left join showtimes s on s.room_id = r.id
left join bookings b on b.showtime_id = s.id and b.status = 'CONFIRMED'
group by r.id, r.name
order by doanh_thu desc, room_name asc;
