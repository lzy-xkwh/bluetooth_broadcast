package com.poersmart.charge;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;

/**
 * 第二条自恢复通道：JobScheduler 持久化周期任务。
 * 闹钟被 MagicOS 清掉或延后时，作业调度仍有机会把常驻服务重新拉起来。
 */
public class WatchdogJobService extends JobService {
    private static final int JOB_ID = 4201;
    private static final long INTERVAL_MS = 6L * 60L * 60L * 1000L;

    static void schedule(Context context) {
        if (Build.VERSION.SDK_INT < 21) return;
        JobScheduler scheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 24 && scheduler.getPendingJob(JOB_ID) != null) return;
            JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(context, WatchdogJobService.class))
                    .setPeriodic(INTERVAL_MS)
                    .setPersisted(true)
                    .build();
            scheduler.schedule(job);
        } catch (RuntimeException ignored) {}
    }

    @Override public boolean onStartJob(JobParameters params) {
        // JobService 不在 Android 12+ 的“后台启动前台服务”豁免清单里，
        // 只有关闭电池优化后才能拉起；失败时交给闹钟通道继续尝试。
        if (!ServiceStart.start(this, KeyBroadcastService.ACTION_SHOW, "job_scheduler")) {
            NotificationWatchdogReceiver.scheduleSoon(this);
        }
        return false;
    }

    @Override public boolean onStopJob(JobParameters params) {
        return false;
    }
}
