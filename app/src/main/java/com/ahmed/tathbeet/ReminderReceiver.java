package com.ahmed.tathbeet;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String a = intent == null ? null : intent.getAction();
        if (Reminder.A_HOUR.equals(a)) {
            Reminder.snooze(context, false);
        } else if (Reminder.A_NIGHT.equals(a)) {
            Reminder.snooze(context, true);
        } else {
            Reminder.tick(context);
        }
    }
}
