package in.forceracing.bot;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

public class BotAlertJobService extends JobService {
  private static final int PERIODIC_JOB_ID = 4207;
  private static final int FAST_JOB_ID = 4208;

  public static void schedule(Context ctx) {
    JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
    if (js == null) return;
    if (js.getPendingJob(PERIODIC_JOB_ID) == null) {
      JobInfo periodic = new JobInfo.Builder(PERIODIC_JOB_ID, new ComponentName(ctx, BotAlertJobService.class))
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
        .setPeriodic(15L * 60L * 1000L)
        .setPersisted(true)
        .build();
      js.schedule(periodic);
    }
    scheduleFastCheck(ctx);
  }

  public static void scheduleFastCheck(Context ctx) {
    JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
    if (js == null) return;
    JobInfo fast = new JobInfo.Builder(FAST_JOB_ID, new ComponentName(ctx, BotAlertJobService.class))
      .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
      .setMinimumLatency(60L * 1000L)
      .setOverrideDeadline(120L * 1000L)
      .build();
    js.schedule(fast);
  }

  @Override
  public boolean onStartJob(final JobParameters params) {
    new Thread(() -> {
      try {
        BotNotifier.pollLatestAndNotify(getApplicationContext());
      } finally {
        scheduleFastCheck(getApplicationContext());
        jobFinished(params, false);
      }
    }).start();
    return true;
  }

  @Override
  public boolean onStopJob(JobParameters params) {
    return true;
  }
}
