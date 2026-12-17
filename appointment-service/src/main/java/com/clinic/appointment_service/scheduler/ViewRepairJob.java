package com.clinic.appointment_service.scheduler;

import com.clinic.appointment_service.service.ViewRebuildService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ViewRepairJob {
    private final ViewRebuildService rebuildService;

    // 啟動 20 秒後第一次執行，之後每 60 秒補一次缺漏
    @Scheduled(initialDelay = 20000, fixedDelay = 60000)
    public void run() {
        rebuildService.rebuild(false);
    }
}