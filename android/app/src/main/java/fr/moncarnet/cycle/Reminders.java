package fr.moncarnet.cycle;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONObject;

import java.util.Calendar;

/** Programme les deux rappels (avant les règles, saisie quotidienne). Textes volontairement neutres. */
final class Reminders {
    static final String DAILY = "fr.moncarnet.cycle.DAILY";
    static final String PERIOD = "fr.moncarnet.cycle.PERIOD";
    private static final String CHANNEL = "rappels";

    private Reminders() { }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("reminders", Context.MODE_PRIVATE);
    }

    static void update(Context c, String json) {
        prefs(c).edit().putString("config", json).apply();
        schedule(c, json);
    }

    static void reschedule(Context c) {
        schedule(c, prefs(c).getString("config", null));
    }

    private static PendingIntent alarmIntent(Context c, String action) {
        Intent i = new Intent(c, ReminderReceiver.class).setAction(action);
        return PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static Calendar at(String time) {
        String[] p = time.split(":");
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, Integer.parseInt(p[0]));
        cal.set(Calendar.MINUTE, Integer.parseInt(p[1]));
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal;
    }

    private static void set(Context c, PendingIntent pi, long when) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
    }

    private static void schedule(Context c, String json) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent daily = alarmIntent(c, DAILY);
        PendingIntent period = alarmIntent(c, PERIOD);
        am.cancel(daily);
        am.cancel(period);
        if (json == null) return;
        try {
            JSONObject o = new JSONObject(json);
            long now = System.currentTimeMillis();
            if (o.optBoolean("remDaily")) {
                Calendar cal = at(o.getString("dailyTime"));
                if (cal.getTimeInMillis() <= now) cal.add(Calendar.DAY_OF_MONTH, 1);
                set(c, daily, cal.getTimeInMillis());
            }
            String next = o.optString("next", "");
            if (o.optBoolean("remPeriod") && !next.isEmpty()) {
                String[] d = next.split("-");
                Calendar cal = at(o.getString("periodTime"));
                cal.set(Integer.parseInt(d[0]), Integer.parseInt(d[1]) - 1, Integer.parseInt(d[2]));
                cal.add(Calendar.DAY_OF_MONTH, -o.optInt("daysBefore", 2));
                if (cal.getTimeInMillis() > now) set(c, period, cal.getTimeInMillis());
            }
        } catch (Exception ignored) { }
    }

    static void show(Context c, int id, String text) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Rappels", NotificationManager.IMPORTANCE_DEFAULT));
            b = new Notification.Builder(c, CHANNEL);
        } else {
            b = new Notification.Builder(c);
        }
        PendingIntent open = PendingIntent.getActivity(c, 1, new Intent(c, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        b.setSmallIcon(R.drawable.ic_notif)
                .setContentTitle("Mon carnet")
                .setContentText(text)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE);
        nm.notify(id, b.build());
    }
}
