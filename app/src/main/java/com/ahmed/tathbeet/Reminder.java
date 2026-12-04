package com.ahmed.tathbeet;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Icon;
import android.service.notification.StatusBarNotification;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * المسؤول عن: حساب "مطلوب النهارده" من ملف البيانات، الإشعار الثابت وأزراره،
 * جدولة التنبيه الجاي، وتحديث الويدجت.
 */
final class Reminder {
    static final String CHANNEL = "daily_v1";
    static final int NOTIF_ID = 1001;
    static final String A_TICK = "com.ahmed.tathbeet.TICK";
    static final String A_HOUR = "com.ahmed.tathbeet.SNOOZE_HOUR";
    static final String A_NIGHT = "com.ahmed.tathbeet.SNOOZE_NIGHT";
    private static final String PREFS = "reminder";
    private static final String K_SNOOZE = "snoozeUntil";

    private Reminder() {}

    static final class Due {
        int count = 0;
        final List<String> titles = new ArrayList<>();
    }

    static final class Cfg {
        int activeStart = 8, activeEnd = 23, busyStart = 8, busyEnd = 17;
        int intervalMin = 60, nightHour = 20, dailyCap = 6;
        boolean busyOn = true, notifOn = true;
    }

    // ---------- قراءة البيانات ----------

    static JSONObject data(Context c) {
        try {
            String s = Store.read(c);
            return s.isEmpty() ? new JSONObject() : new JSONObject(s);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static int hour(int h) {
        return Math.max(0, Math.min(23, h));
    }

    static Cfg cfg(JSONObject d) {
        Cfg k = new Cfg();
        JSONObject s = d.optJSONObject("settings");
        if (s != null) {
            k.activeStart = hour(s.optInt("activeStart", k.activeStart));
            k.activeEnd = hour(s.optInt("activeEnd", k.activeEnd));
            k.busyStart = hour(s.optInt("busyStart", k.busyStart));
            k.busyEnd = hour(s.optInt("busyEnd", k.busyEnd));
            k.nightHour = hour(s.optInt("nightHour", k.nightHour));
            k.intervalMin = s.optInt("intervalMin", k.intervalMin);
            k.dailyCap = s.optInt("dailyCap", k.dailyCap);
            k.busyOn = s.optBoolean("busyOn", k.busyOn);
            k.notifOn = s.optBoolean("notifOn", k.notifOn);
        }
        if (k.intervalMin < 15) k.intervalMin = 15;
        if (k.dailyCap < 1) k.dailyCap = 1;
        return k;
    }

    /** نفس منطق شاشة "النهارده" في الواجهة. */
    static Due due(JSONObject d, Cfg k) {
        Due r = new Due();
        String today = LocalDate.now().toString();
        JSONObject log = d.optJSONObject("log");
        JSONObject tl = log == null ? null : log.optJSONObject(today);

        JSONObject q = d.optJSONObject("quran");
        if (q != null && q.optBoolean("active") && !q.optBoolean("finished")
                && (tl == null || !tl.optBoolean("newDone"))) {
            r.count++;
            r.titles.add("حفظ جديد: " + q.optString("nextLabel", ""));
        }

        List<JSONObject> lessons = new ArrayList<>();
        JSONArray items = d.optJSONArray("items");
        if (items != null) {
            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.optJSONObject(i);
                if (it == null || it.optBoolean("archived")) continue;
                String nd = it.optString("nextDue", "");
                if (nd.isEmpty() || nd.compareTo(today) > 0) continue;
                if ("quran".equals(it.optString("type"))) {
                    r.count++;
                    r.titles.add(it.optString("title", "مراجعة قرآن"));
                } else {
                    lessons.add(it);
                }
            }
        }
        lessons.sort((a, b) -> a.optString("nextDue").compareTo(b.optString("nextDue")));
        int doneToday = tl == null ? 0 : tl.optInt("ln", 0);
        int room = Math.max(0, k.dailyCap - doneToday);
        int n = Math.min(room, lessons.size());
        for (int i = 0; i < n; i++) {
            r.count++;
            r.titles.add(lessons.get(i).optString("title", "مراجعة درس"));
        }
        return r;
    }

    private static String lines(Due due, int max) {
        StringBuilder sb = new StringBuilder();
        int n = Math.min(max, due.titles.size());
        for (int i = 0; i < n; i++) {
            if (i > 0) sb.append('\n');
            sb.append("• ").append(due.titles.get(i));
        }
        if (due.titles.size() > n) sb.append("\n… و").append(due.titles.size() - n).append(" كمان");
        return sb.toString();
    }

    // ---------- التوقيت ----------

    private static boolean inRange(int h, int a, int b) {
        if (a == b) return false;
        if (a < b) return h >= a && h < b;
        return h >= a || h < b; // فترة بتعدي نص الليل
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean allowedNow(Context c, Cfg k) {
        if (!k.notifOn) return false;
        if (System.currentTimeMillis() < prefs(c).getLong(K_SNOOZE, 0)) return false;
        int h = LocalTime.now().getHour();
        if (!inRange(h, k.activeStart, k.activeEnd)) return false;
        return !(k.busyOn && inRange(h, k.busyStart, k.busyEnd));
    }

    private static long nextAtHour(int h) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime t = LocalDate.now().atTime(h, 0);
        if (!t.isAfter(now.plusMinutes(1))) t = t.plusDays(1);
        return t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    static void schedule(Context c, Cfg k) {
        long now = System.currentTimeMillis();
        long next = now + k.intervalMin * 60_000L;
        long snooze = prefs(c).getLong(K_SNOOZE, 0);
        if (snooze > now + 60_000L) next = Math.min(next, snooze);
        // نصحى بالظبط أول ما الفترة المسموحة تبدأ أو الشغل يخلص
        next = Math.min(next, nextAtHour(k.activeStart));
        if (k.busyOn) next = Math.min(next, nextAtHour(k.busyEnd));

        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        Intent i = new Intent(c, ReminderReceiver.class).setAction(A_TICK);
        PendingIntent pi = PendingIntent.getBroadcast(c, 100, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi);
    }

    // ---------- الإشعار ----------

    static void ensureChannel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null || nm.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "تذكير المراجعة",
                NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("إشعار ثابت بمطلوب النهارده لحد ما تخلّصه");
        nm.createNotificationChannel(ch);
    }

    static PendingIntent openApp(Context c) {
        Intent i = new Intent(c, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, 0, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static Notification.Action action(Context c, String title, String act, int req) {
        Intent i = new Intent(c, ReminderReceiver.class).setAction(act);
        PendingIntent pi = PendingIntent.getBroadcast(c, req, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Action.Builder(
                Icon.createWithResource(c, R.drawable.ic_stat), title, pi).build();
    }

    static void post(Context c, Due due, boolean alert) {
        ensureChannel(c);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        String first = due.titles.isEmpty() ? "" : due.titles.get(0);
        Notification.Builder b = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(0xFF8B5A2B)
                .setContentTitle("مطلوب النهارده: فاضل " + due.count)
                .setContentText(first)
                .setStyle(new Notification.BigTextStyle().bigText(lines(due, 6)))
                .setOngoing(true)
                .setOnlyAlertOnce(!alert)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(openApp(c))
                .addAction(action(c, "فكّرني بعد ساعة", A_HOUR, 1))
                .addAction(action(c, "مشغول.. بالليل", A_NIGHT, 2));
        try {
            nm.notify(NOTIF_ID, b.build());
        } catch (SecurityException ignored) {
            // الإذن مش متاح
        }
    }

    static void cancel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(NOTIF_ID);
    }

    static boolean isShowing(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return false;
        try {
            for (StatusBarNotification s : nm.getActiveNotifications()) {
                if (s.getId() == NOTIF_ID) return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    // ---------- الويدجت ----------

    static void updateWidgets(Context c, JSONObject d, Due due) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        if (m == null) return;
        int[] ids = m.getAppWidgetIds(new ComponentName(c, WidgetProvider.class));
        if (ids == null || ids.length == 0) return;
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        if (due.count == 0) {
            v.setTextViewText(R.id.wCount, "✓");
            v.setTextViewText(R.id.wSub, "خلّصت مطلوب النهارده");
            v.setTextViewText(R.id.wList, "");
        } else {
            v.setTextViewText(R.id.wCount, String.valueOf(due.count));
            v.setTextViewText(R.id.wSub, "فاضل عليك النهارده");
            v.setTextViewText(R.id.wList, lines(due, 4));
        }
        int streak = d.optInt("streak", 0);
        v.setTextViewText(R.id.wStreak, streak > 0 ? ("🔥 " + streak) : "");
        v.setOnClickPendingIntent(R.id.wRoot, openApp(c));
        m.updateAppWidget(ids, v);
    }

    // ---------- نقاط الدخول ----------

    /** كل ساعة (أو حسب الإعداد): نبّه لو فيه مطلوب والوقت مناسب. */
    static void tick(Context c) {
        JSONObject d = data(c);
        Cfg k = cfg(d);
        Due due = due(d, k);
        updateWidgets(c, d, due);
        if (due.count == 0) cancel(c);
        else if (allowedNow(c, k)) post(c, due, true);
        schedule(c, k);
    }

    /** بعد أي تعديل في التطبيق: حدّث الإشعار الموجود والويدجت من غير رنة. */
    static void refresh(Context c) {
        JSONObject d = data(c);
        Cfg k = cfg(d);
        Due due = due(d, k);
        updateWidgets(c, d, due);
        if (due.count == 0) cancel(c);
        else if (isShowing(c)) post(c, due, false);
        schedule(c, k);
    }

    /** زرار "جرّب الإشعار" في الإعدادات. */
    static void test(Context c) {
        JSONObject d = data(c);
        Due due = due(d, cfg(d));
        if (due.count == 0) {
            due.count = 1;
            due.titles.add("ده إشعار تجربة — مفيش مطلوب دلوقتي");
        }
        post(c, due, true);
    }

    static void snooze(Context c, boolean night) {
        JSONObject d = data(c);
        Cfg k = cfg(d);
        long now = System.currentTimeMillis();
        long until;
        if (!night) {
            until = now + 3_600_000L;
        } else {
            LocalDateTime t = LocalDate.now().atTime(k.nightHour, 0);
            until = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            if (until <= now + 60_000L) until = now + 2 * 3_600_000L; // عدّى ميعاد الليل: ساعتين
        }
        prefs(c).edit().putLong(K_SNOOZE, until).apply();
        cancel(c);
        schedule(c, k);
    }
}
