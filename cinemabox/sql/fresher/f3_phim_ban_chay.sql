-- F3. Phim bán chạy (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;
select m.id, m.title,
       sum(b.quantity) as total_tickets_sold
from movies m
join showtimes s on m.id = s.movie_id
join bookings b on s.id = b.showtimme_id
where b.status = 'CONFIRMED'
group by m.id, m.id, m.title
order by total_tickets_sold DESC;