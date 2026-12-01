-- F2. Doanh thu theo phòng chiếu (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;
select r.id, r.name,
       sum(b.total_amoumt) as revenue
from rooms r
join showtimes s on r.id = s.room_id
join bookings b on s.id = b.showtime_id
where b.status = 'CONFIRMED'
group by r.id, r.id, r.name
order by revenue DESC;