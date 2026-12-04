package com.ahmed.tathbeet;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** بعد إعادة تشغيل الموبايل أو تحديث التطبيق: نرجّع جدولة التنبيهات. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Reminder.tick(context);
    }
}
