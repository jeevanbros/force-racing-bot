package in.forceracing.bot;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

public class BotAlertJobService extends JobService {
  private static final int JOB_ID = 4207;

  public static void schedule(Context ctx) {
    JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
    if (js == null) return;
    JobInfo existing = js.getPendingJob(JOB_ID);
    if (existing != null) return;
    JobInfo info = new JobInfo.Builder(JOB_ID, new ComponentName(ctx, BotAlertJobService.class))
      .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
      .setPeriodic(15L * 60L * 1000L)
      .setPersisted(true)
      .build();
    js.schedule(info);
  }

  @Override
  public boolean onStartJob(final JobParameters params) {
    new Thread(() -> {
      try {
        BotNotifier.pollLatestAndNotify(getApplicationContext());
      } finally {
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
