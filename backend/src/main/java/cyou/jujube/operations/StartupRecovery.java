package cyou.jujube.operations;

import cyou.jujube.common.FlowLog;
import cyou.jujube.storage.Database;
import java.time.Clock;
import java.util.Map;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** 独立恢复计费账本、会话锁和中断请求。兼容导入任务只能在该过程成功后开始调度。 */
@Component
public class StartupRecovery {
  private final Database db;
  private final Clock clock;
  private volatile boolean recovered;

  public StartupRecovery(Database db, Clock clock) {
    this.db = db;
    this.clock = clock;
  }

  public boolean completed() {
    return recovered;
  }

  @EventListener(ApplicationReadyEvent.class)
  public void recover() {
    recovered = false;
    // 重启时无法知道旧模型请求是否收费：费用保留为 UNCERTAIN，付费提取任务暂停。
    // 本地解析和免费向量发布可重新排队；不能把所有 RUNNING 都无条件自动重试。
    db.transaction(
        sql -> {
          sql.update(
              "UPDATE ai_calls SET status=CASE WHEN reserved>0 THEN 'UNCERTAIN' ELSE 'FAILED' END,actual=CASE WHEN reserved>0 THEN actual ELSE 0 END,error_code='PROCESS_RESTARTED' WHERE status='RESERVED'");
          sql.update(
              "UPDATE jobs SET status=CASE WHEN type='EXTRACT' THEN 'PAUSED' ELSE 'QUEUED' END,error_code='PROCESS_RESTARTED',updated_at=? WHERE status='RUNNING'",
              clock.millis());
          sql.update(
              "UPDATE jobs SET status='PAUSED',error_code='RECONCILIATION_REQUIRED',updated_at=? WHERE type='EXTRACT' AND status='QUEUED' AND EXISTS(SELECT 1 FROM ai_calls a WHERE a.request_id=jobs.id AND a.reserved>0 AND a.status='UNCERTAIN')",
              clock.millis());
          return null;
        });
    db.sessions().update("UPDATE chat_requests SET status='UNCERTAIN' WHERE status='RUNNING'");
    db.sessions().update("UPDATE visitor_sessions SET lock_id=NULL,lock_until=0");
    recovered = true;
    FlowLog.step("JOB", "启动恢复完成：本地任务可续跑，不确定的付费任务等待人工核对", Map.of());
  }
}
