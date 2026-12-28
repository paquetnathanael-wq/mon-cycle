package fr.moncarnet.cycle;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Affiche le rappel, puis reprogramme (aussi après redémarrage, mise à jour ou changement d'heure). */
public class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (Reminders.DAILY.equals(a)) Reminders.show(c, 1, "Un petit mot pour aujourd'hui ?");
        else if (Reminders.PERIOD.equals(a)) Reminders.show(c, 2, "Pense à consulter ton carnet.");
        Reminders.reschedule(c);
    }
}
