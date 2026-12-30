package com.lion.orderplatform.inventory.app.executor.command;

import com.lion.orderplatform.inventory.domain.gateway.ReconcileGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockCacheGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockGateway;
import com.lion.orderplatform.inventory.domain.stock.ReconcileDiff;
import com.lion.orderplatform.inventory.domain.stock.ReconcileStatus;
import com.lion.orderplatform.inventory.domain.stock.Stock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReconcileStockCmdExeTest {

    @Mock
    private StockGateway stockGateway;
    @Mock
    private StockCacheGateway stockCacheGateway;
    @Mock
    private ReconcileGateway reconcileGateway;

    private ReconcileStockCmdExe exe;

    @BeforeEach
    void setUp() {
        exe = new ReconcileStockCmdExe(stockGateway, stockCacheGateway, reconcileGateway);
    }

    private static ReconcileDiff existing(ReconcileStatus status) {
        return new ReconcileDiff(9L, "STOCK", "1", 10, 12, status, LocalDateTime.now().minusMinutes(5), LocalDateTime.now().minusMinutes(5));
    }

    @Test
    @DisplayName("对账：一致且无记录 -> 不写差异")
    void reconcile_consistent_noRecord() {
        when(stockGateway.findAll()).thenReturn(List.of(new Stock(1L, "SKU", 10, 10)));
        when(stockCacheGateway.readAvailable(1L)).thenReturn(10L);
        when(reconcileGateway.find("STOCK", "1")).thenReturn(null);

        exe.execute();

        verify(reconcileGateway, never()).save(any());
        verify(reconcileGateway, never()).update(any());
    }

    @Test
    @DisplayName("对账：不一致且无记录 -> 新增 OPEN 差异（diff = expected - actual）")
    void reconcile_mismatch_insertsOpenDiff() {
        when(stockGateway.findAll()).thenReturn(List.of(new Stock(1L, "SKU", 10, 10)));
        when(stockCacheGateway.readAvailable(1L)).thenReturn(15L);
        when(reconcileGateway.find("STOCK", "1")).thenReturn(null);

        exe.execute();

        ArgumentCaptor<ReconcileDiff> captor = ArgumentCaptor.forClass(ReconcileDiff.class);
        verify(reconcileGateway).save(captor.capture());
        ReconcileDiff saved = captor.getValue();
        assertEquals("STOCK", saved.bizType());
        assertEquals("1", saved.bizId());
        assertEquals(10, saved.expected());
        assertEquals(15, saved.actual());
        assertEquals(-5, saved.diff());
        assertEquals(ReconcileStatus.OPEN, saved.status());
    }

    @Test
    @DisplayName("对账：不一致且已有 OPEN 记录 -> 更新为最新值，不新增记录")
    void reconcile_mismatch_updatesExistingOpen() {
        when(stockGateway.findAll()).thenReturn(List.of(new Stock(1L, "SKU", 10, 10)));
        when(stockCacheGateway.readAvailable(1L)).thenReturn(14L);
        when(reconcileGateway.find("STOCK", "1")).thenReturn(existing(ReconcileStatus.OPEN));

        exe.execute();

        verify(reconcileGateway, never()).save(any());
        ArgumentCaptor<ReconcileDiff> captor = ArgumentCaptor.forClass(ReconcileDiff.class);
        verify(reconcileGateway).update(captor.capture());
        ReconcileDiff updated = captor.getValue();
        assertEquals(9L, updated.id());
        assertEquals(14, updated.actual());
        assertEquals(-4, updated.diff());
        assertEquals(ReconcileStatus.OPEN, updated.status());
    }

    @Test
    @DisplayName("对账：恢复一致且存在 OPEN 记录 -> 置 RESOLVED")
    void reconcile_recovered_marksResolved() {
        when(stockGateway.findAll()).thenReturn(List.of(new Stock(1L, "SKU", 10, 10)));
        when(stockCacheGateway.readAvailable(1L)).thenReturn(10L);
        when(reconcileGateway.find("STOCK", "1")).thenReturn(existing(ReconcileStatus.OPEN));

        exe.execute();

        ArgumentCaptor<ReconcileDiff> captor = ArgumentCaptor.forClass(ReconcileDiff.class);
        verify(reconcileGateway).update(captor.capture());
        assertEquals(ReconcileStatus.RESOLVED, captor.getValue().status());
        assertEquals(0, captor.getValue().diff());
    }

    @Test
    @DisplayName("对账：已 RESOLVED 的记录再次一致 -> 不更新")
    void reconcile_resolvedAndConsistent_noUpdate() {
        when(stockGateway.findAll()).thenReturn(List.of(new Stock(1L, "SKU", 10, 10)));
        when(stockCacheGateway.readAvailable(1L)).thenReturn(10L);
        when(reconcileGateway.find("STOCK", "1")).thenReturn(existing(ReconcileStatus.RESOLVED));

        exe.execute();

        verify(reconcileGateway, never()).update(any());
        verify(reconcileGateway, never()).save(any());
    }

    @Test
    @DisplayName("对账：已 RESOLVED 的记录再次不一致 -> 重新 OPEN")
    void reconcile_resolvedThenMismatch_reopens() {
        when(stockGateway.findAll()).thenReturn(List.of(new Stock(1L, "SKU", 10, 10)));
        when(stockCacheGateway.readAvailable(1L)).thenReturn(7L);
        when(reconcileGateway.find("STOCK", "1")).thenReturn(existing(ReconcileStatus.RESOLVED));

        exe.execute();

        ArgumentCaptor<ReconcileDiff> captor = ArgumentCaptor.forClass(ReconcileDiff.class);
        verify(reconcileGateway).update(captor.capture());
        assertEquals(ReconcileStatus.OPEN, captor.getValue().status());
        assertEquals(3, captor.getValue().diff());
    }

    @Test
    @DisplayName("对账：Redis 中无 key（null）-> 跳过，不记差异")
    void reconcile_redisKeyMissing_skipped() {
        when(stockGateway.findAll()).thenReturn(List.of(new Stock(1L, "SKU", 10, 10)));
        when(stockCacheGateway.readAvailable(1L)).thenReturn(null);

        exe.execute();

        verify(reconcileGateway, never()).find(anyString(), anyString());
        verify(reconcileGateway, never()).save(any());
    }
}
