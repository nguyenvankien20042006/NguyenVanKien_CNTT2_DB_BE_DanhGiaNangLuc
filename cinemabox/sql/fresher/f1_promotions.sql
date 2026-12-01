-- F1. Lệnh CREATE TABLE promotions (xem đề). Chỉ tạo bảng promotions, không sửa bảng có sẵn.
create table promotions (
    id               bigint auto_increment primary key,
    code             varchar(20) not null,
    discount_percent int         not null,
    movie_id         bigint,
    valid_from       date        not null,
    valid_to         date        not null,
    created_at       timestamp   not null default current_timestamp,
    constraint uq_promotions_code             unique (code),
    constraint fk_promotions_movie            foreign key (movie_id) references movies (id),
    constraint ck_promotions_discount_percent check (discount_percent between 1 and 50),
    constraint ck_promotions_valid_dates      check (valid_to >= valid_from)
);
