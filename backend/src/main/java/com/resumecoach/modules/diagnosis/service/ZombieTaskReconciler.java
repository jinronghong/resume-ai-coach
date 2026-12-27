package com.resumecoach.modules.diagnosis.service;

import com.resumecoach.modules.billing.service.CreditBillingService;
import com.resumecoach.modules.diagnosis.dto.TimeoutTaskInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class ZombieTaskReconciler {

    private static final Logger log = LoggerFactory.getLogger(ZombieTaskReconciler.class);

    private final DiagnosisService diagnosisService;
    private final CreditBillingService creditBillingService;

    public ZombieTaskReconciler(DiagnosisService diagnosisService, CreditBillingService creditBillingService) {
        this.diagnosisService = diagnosisService;
        this.creditBillingService = creditBillingService;
    }

    @Scheduled(fixedDelay = 300_000)
    public void reconcile() {
        List<TimeoutTaskInfo> timeoutTasks;
        try {
            timeoutTasks = diagnosisService.findTimeoutRunningTasks();
        } catch (Exception e) {
            log.error("扫描超时 RUNNING 诊断任务失败", e);
            return;
        }

        for (TimeoutTaskInfo task : timeoutTasks) {
            try {
                // 先通过 DiagnosisService 做 CAS 状态流转（RUNNING -> FAILED），只有 CAS 成功的执行者才去退款
                boolean markedFailed = diagnosisService.markFailedIfRunning(task.taskId(), task.userId());
                if (markedFailed && task.costCredits() != null && task.costCredits() > 0) {
                    creditBillingService.refund(task.userId(), "DIAG:" + task.taskId(), task.costCredits());
                    log.warn("僵尸诊断任务已回收并退款, taskId={}, userId={}, cost={}",
                            task.taskId(), task.userId(), task.costCredits());
                }
            } catch (Exception e) {
                log.error("僵尸任务对账处理异常, taskId={}", task.taskId(), e);
            }
        }
    }
}
