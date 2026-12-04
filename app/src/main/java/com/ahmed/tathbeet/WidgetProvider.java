package com.ahmed.tathbeet;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;

import org.json.JSONObject;

public class WidgetProvider extends AppWidgetProvider {
    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        JSONObject d = Reminder.data(context);
        Reminder.updateWidgets(context, d, Reminder.due(d, Reminder.cfg(d)));
    }
}
