package com.lion.orderplatform.order.adapter.job;

import com.lion.orderplatform.order.app.executor.command.ArchiveOrdersCmdExe;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 订单归档定时任务：默认每小时执行一次（{@code order.archive.interval-ms}）。
 */
@Component
@RequiredArgsConstructor
public class OrderArchiveJob {

    private static final Logger log = LoggerFactory.getLogger(OrderArchiveJob.class);

    private final ArchiveOrdersCmdExe archiveOrdersCmdExe;

    @Scheduled(fixedDelayString = "${order.archive.interval-ms:3600000}")
    public void run() {
        try {
            archiveOrdersCmdExe.execute();
        } catch (Exception e) {
            log.error("Order archive job failed", e);
        }
    }
}
