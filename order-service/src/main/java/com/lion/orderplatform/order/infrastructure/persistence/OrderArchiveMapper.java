package com.lion.orderplatform.order.infrastructure.persistence;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 订单归档 SQL：INSERT ... SELECT 批量搬冷数据（不把整行读进内存再回写），DELETE 主表。
 * 明细（t_order_item）与主表（t_order）一起搬，保证归档后冷数据仍完整可查。
 */
@Mapper
public interface OrderArchiveMapper {

    String IN_ORDER_NOS = "<foreach collection='orderNos' item='no' open='(' separator=',' close=')'>#{no}</foreach>";

    @Select("SELECT order_no FROM t_order "
            + "WHERE status IN ('COMPLETED', 'CANCELLED', 'REFUNDED') AND updated_at < #{cutoff} "
            + "ORDER BY updated_at ASC LIMIT #{limit}")
    List<String> findArchivable(@Param("cutoff") LocalDateTime cutoff, @Param("limit") int limit);

    @Insert("<script>INSERT INTO t_order_archive (id, order_no, user_id, total_amount, original_amount, discount_amount, "
            + "user_coupon_id, refunded_amount, status, expire_at, created_at, updated_at, archived_at) "
            + "SELECT id, order_no, user_id, total_amount, original_amount, discount_amount, user_coupon_id, "
            + "refunded_amount, status, expire_at, created_at, updated_at, #{archivedAt} FROM t_order "
            + "WHERE order_no IN " + IN_ORDER_NOS + "</script>")
    int archiveOrders(@Param("orderNos") List<String> orderNos, @Param("archivedAt") LocalDateTime archivedAt);

    @Insert("<script>INSERT INTO t_order_item_archive (id, order_no, sku_id, sku_name, price, qty, discount_amount, archived_at) "
            + "SELECT id, order_no, sku_id, sku_name, price, qty, discount_amount, #{archivedAt} FROM t_order_item "
            + "WHERE order_no IN " + IN_ORDER_NOS + "</script>")
    int archiveItems(@Param("orderNos") List<String> orderNos, @Param("archivedAt") LocalDateTime archivedAt);

    @Delete("<script>DELETE FROM t_order_item WHERE order_no IN " + IN_ORDER_NOS + "</script>")
    int deleteItems(@Param("orderNos") List<String> orderNos);

    @Delete("<script>DELETE FROM t_order WHERE order_no IN " + IN_ORDER_NOS + "</script>")
    int deleteOrders(@Param("orderNos") List<String> orderNos);
}
