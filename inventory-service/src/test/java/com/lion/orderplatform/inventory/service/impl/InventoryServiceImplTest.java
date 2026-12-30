package com.lion.orderplatform.inventory.service.impl;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.dto.ReserveRequest;
import com.lion.orderplatform.common.enums.ReservationStatus;
import com.lion.orderplatform.inventory.entity.StockEntity;
import com.lion.orderplatform.inventory.entity.StockReservationEntity;
import com.lion.orderplatform.inventory.mapper.StockMapper;
import com.lion.orderplatform.inventory.mapper.StockReservationMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventoryServiceImplTest {

    @Mock
    private StockMapper stockMapper;
    @Mock
    private StockReservationMapper reservationMapper;
    @Mock
    private StringRedisTemplate stringRedisTemplate;

    private InventoryServiceImpl service;

    /** Lambda Wrapper 依赖实体 TableInfo 元数据，无 Spring 容器时手动初始化。 */
    @BeforeAll
    static void initLambdaCache() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, StockEntity.class);
        TableInfoHelper.initTableInfo(assistant, StockReservationEntity.class);
    }

    @BeforeEach
    void setUp() {
        service = new InventoryServiceImpl(stockMapper, reservationMapper, stringRedisTemplate);
    }

    private static StockEntity stock(long skuId, int available) {
        StockEntity stock = new StockEntity();
        stock.setSkuId(skuId);
        stock.setSkuName("SKU-" + skuId);
        stock.setTotalStock(available);
        stock.setAvailableStock(available);
        return stock;
    }

    private static StockReservationEntity reservation(String orderNo, long skuId, int qty, String status) {
        StockReservationEntity r = new StockReservationEntity();
        r.setId(1L);
        r.setOrderNo(orderNo);
        r.setSkuId(skuId);
        r.setQty(qty);
        r.setStatus(status);
        return r;
    }

    private static ReserveRequest request(String orderNo, long skuId, int qty) {
        return new ReserveRequest(orderNo, List.of(new ReserveRequest.ReserveItem(skuId, qty)));
    }

    private void luaReturns(Long value) {
        when(stringRedisTemplate.execute(any(RedisScript.class), anyList(), anyString())).thenReturn(value);
    }

    // ------------------------------------------------------------ reserve

    @Test
    @DisplayName("reserve: 库存充足 -> Redis 预扣 + DB 扣减 + 写预扣流水")
    void reserve_happyPath() {
        when(reservationMapper.selectOne(any())).thenReturn(null);
        when(stockMapper.selectById(1L)).thenReturn(stock(1L, 10));
        luaReturns(1L);
        when(stockMapper.update(isNull(), any())).thenReturn(1);
        when(reservationMapper.insert(any(StockReservationEntity.class))).thenReturn(1);

        service.reserve(request("O1", 1L, 2));

        verify(stockMapper).update(isNull(), any());
        verify(reservationMapper).insert(any(StockReservationEntity.class));
    }

    @Test
    @DisplayName("reserve: Redis 判定库存不足 -> 抛 STOCK_INSUFFICIENT，不扣 DB")
    void reserve_insufficientStock() {
        when(reservationMapper.selectOne(any())).thenReturn(null);
        when(stockMapper.selectById(1L)).thenReturn(stock(1L, 1));
        luaReturns(0L);

        BizException ex = assertThrows(BizException.class, () -> service.reserve(request("O1", 1L, 2)));

        assertEquals(ErrorCode.B_STOCK_INSUFFICIENT.getCode(), ex.getCode());
        verify(stockMapper, never()).update(isNull(), any());
        verify(reservationMapper, never()).insert(any(StockReservationEntity.class));
    }

    @Test
    @DisplayName("reserve: Redis key 不存在（-1）-> 降级为 DB 条件更新")
    void reserve_fallsBackToDatabaseWhenRedisKeyMissing() {
        when(reservationMapper.selectOne(any())).thenReturn(null);
        when(stockMapper.selectById(1L)).thenReturn(stock(1L, 10));
        luaReturns(-1L);
        when(stockMapper.update(isNull(), any())).thenReturn(1);
        when(reservationMapper.insert(any(StockReservationEntity.class))).thenReturn(1);

        service.reserve(request("O1", 1L, 2));

        verify(stockMapper).update(isNull(), any());
        verify(reservationMapper).insert(any(StockReservationEntity.class));
    }

    @Test
    @DisplayName("reserve: DB 条件更新失败（并发扣减后库存不足）-> 退款 Redis 并抛异常")
    void reserve_dbConditionalUpdateFails_refundsRedis() {
        when(reservationMapper.selectOne(any())).thenReturn(null);
        when(stockMapper.selectById(1L)).thenReturn(stock(1L, 10));
        luaReturns(1L);
        when(stockMapper.update(isNull(), any())).thenReturn(0);

        assertThrows(BizException.class, () -> service.reserve(request("O1", 1L, 2)));

        // 1 次预扣 + 1 次补偿回补
        verify(stringRedisTemplate, org.mockito.Mockito.times(2))
                .execute(any(RedisScript.class), anyList(), anyString());
        verify(reservationMapper, never()).insert(any(StockReservationEntity.class));
    }

    @Test
    @DisplayName("reserve: 同一订单重复预扣 -> 幂等返回，不重复扣减")
    void reserve_idempotentForReservedOrder() {
        when(reservationMapper.selectOne(any()))
                .thenReturn(reservation("O1", 1L, 2, ReservationStatus.RESERVED.name()));

        service.reserve(request("O1", 1L, 2));

        verify(stockMapper, never()).selectById(any());
        verify(stockMapper, never()).update(isNull(), any());
        verify(reservationMapper, never()).insert(any(StockReservationEntity.class));
    }

    @Test
    @DisplayName("reserve: 预扣已释放的订单再次预扣 -> RESERVATION_RELEASED")
    void reserve_releasedReservationRejected() {
        when(reservationMapper.selectOne(any()))
                .thenReturn(reservation("O1", 1L, 2, ReservationStatus.RELEASED.name()));

        BizException ex = assertThrows(BizException.class, () -> service.reserve(request("O1", 1L, 2)));
        assertEquals(ErrorCode.B_RESERVATION_RELEASED.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("reserve: SKU 不存在 -> STOCK_NOT_FOUND")
    void reserve_stockNotFound() {
        when(reservationMapper.selectOne(any())).thenReturn(null);
        when(stockMapper.selectById(99L)).thenReturn(null);

        BizException ex = assertThrows(BizException.class, () -> service.reserve(request("O1", 99L, 1)));
        assertEquals(ErrorCode.B_STOCK_NOT_FOUND.getCode(), ex.getCode());
    }

    // ------------------------------------------------------------ confirm

    @Test
    @DisplayName("confirm: RESERVED -> CONFIRMED")
    void confirm_success() {
        when(reservationMapper.update(isNull(), any())).thenReturn(1);

        service.confirm("O1");

        verify(reservationMapper).update(isNull(), any());
        verify(reservationMapper, never()).selectCount(any());
    }

    @Test
    @DisplayName("confirm: 已确认过 -> 幂等（不抛异常）")
    void confirm_alreadyConfirmedIsIdempotent() {
        when(reservationMapper.update(isNull(), any())).thenReturn(0);
        when(reservationMapper.selectCount(any())).thenReturn(1L);

        service.confirm("O1");

        verify(reservationMapper).selectCount(any());
    }

    @Test
    @DisplayName("confirm: 无预扣记录 -> RESERVATION_NOT_FOUND")
    void confirm_noReservationThrows() {
        when(reservationMapper.update(isNull(), any())).thenReturn(0);
        when(reservationMapper.selectCount(any())).thenReturn(0L);

        BizException ex = assertThrows(BizException.class, () -> service.confirm("O404"));
        assertEquals(ErrorCode.B_RESERVATION_NOT_FOUND.getCode(), ex.getCode());
    }

    // ------------------------------------------------------------ release

    @Test
    @DisplayName("release: RESERVED -> RELEASED，回补 DB 与 Redis 库存")
    void release_restoresStock() {
        when(reservationMapper.selectList(any()))
                .thenReturn(List.of(reservation("O1", 1L, 2, ReservationStatus.RESERVED.name())));
        when(reservationMapper.update(isNull(), any())).thenReturn(1);
        when(stockMapper.update(isNull(), any())).thenReturn(1);

        service.release("O1");

        verify(stockMapper).update(isNull(), any());
        verify(stringRedisTemplate).execute(any(RedisScript.class), anyList(), anyString());
    }

    @Test
    @DisplayName("release: 已释放 -> 幂等，不重复回补")
    void release_alreadyReleasedIsNoop() {
        when(reservationMapper.selectList(any()))
                .thenReturn(List.of(reservation("O1", 1L, 2, ReservationStatus.RELEASED.name())));

        service.release("O1");

        verify(reservationMapper, never()).update(isNull(), any());
        verify(stockMapper, never()).update(isNull(), any());
    }

    @Test
    @DisplayName("release: 已确认（支付成功）-> 不释放")
    void release_confirmedReservationSkipped() {
        when(reservationMapper.selectList(any()))
                .thenReturn(List.of(reservation("O1", 1L, 2, ReservationStatus.CONFIRMED.name())));

        service.release("O1");

        verify(stockMapper, never()).update(isNull(), any());
    }

    @Test
    @DisplayName("release: 无预扣记录 -> RESERVATION_NOT_FOUND")
    void release_noReservationThrows() {
        when(reservationMapper.selectList(any())).thenReturn(List.of());

        BizException ex = assertThrows(BizException.class, () -> service.release("O404"));
        assertEquals(ErrorCode.B_RESERVATION_NOT_FOUND.getCode(), ex.getCode());
    }

    // -------------------------------------------------------------- query

    @Test
    @DisplayName("getStock: 返回可用库存")
    void getStock_returnsStock() {
        when(stockMapper.selectById(1L)).thenReturn(stock(1L, 8));

        var response = service.getStock(1L);

        assertEquals(8, response.availableStock());
        assertEquals("SKU-1", response.skuName());
    }

    @Test
    @DisplayName("reserve: 多 SKU 中第二个失败 -> 第一个已预扣的 Redis 扣减被补偿回补")
    void reserve_partialFailureCompensatesPreviousItem() {
        when(reservationMapper.selectOne(any())).thenReturn(null);
        when(stockMapper.selectById(1L)).thenReturn(stock(1L, 10));
        when(stockMapper.selectById(2L)).thenReturn(stock(2L, 0));
        // 第一次（sku 1）返回 1（成功），第二次（sku 2）返回 0（不足）
        when(stringRedisTemplate.execute(any(RedisScript.class), anyList(), anyString()))
                .thenReturn(1L, 0L);
        when(stockMapper.update(isNull(), any())).thenReturn(1);
        when(reservationMapper.insert(any(StockReservationEntity.class))).thenReturn(1);

        ReserveRequest multi = new ReserveRequest("O2", List.of(
                new ReserveRequest.ReserveItem(1L, 1),
                new ReserveRequest.ReserveItem(2L, 1)));

        assertThrows(BizException.class, () -> service.reserve(multi));

        // sku1 的预扣（1 次）+ sku2 的不足判定（1 次）+ 失败后对 sku1 的补偿回补（1 次）
        verify(stringRedisTemplate, org.mockito.Mockito.times(3))
                .execute(any(RedisScript.class), anyList(), anyString());
        // DB 扣减由事务回滚撤销；单测中仅验证只对 sku1 执行过 1 次条件更新
        verify(stockMapper, org.mockito.Mockito.times(1)).update(isNull(), any());
    }
}
