package fr.moncarnet.cycle;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONObject;

import java.util.Iterator;

/** Base SQLite privée de l'application : une ligne par jour noté, plus les réglages. */
public class DbHelper extends SQLiteOpenHelper {

    public DbHelper(Context c) {
        super(c, "carnet.db", null, 1);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE days(date TEXT PRIMARY KEY, data TEXT NOT NULL)");
        db.execSQL("CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldV, int newV) {
        // Version 1 : rien à migrer
    }

    public String loadJson() throws Exception {
        SQLiteDatabase db = getReadableDatabase();
        JSONObject root = new JSONObject();
        JSONObject days = new JSONObject();
        try (Cursor c = db.rawQuery("SELECT date,data FROM days", null)) {
            while (c.moveToNext()) days.put(c.getString(0), new JSONObject(c.getString(1)));
        }
        root.put("days", days);
        try (Cursor c = db.rawQuery("SELECT value FROM meta WHERE key='settings'", null)) {
            if (c.moveToFirst()) root.put("settings", new JSONObject(c.getString(0)));
        }
        return root.toString();
    }

    /** Enregistre l'état complet dans une transaction (tout ou rien). */
    public void saveJson(String json) throws Exception {
        JSONObject root = new JSONObject(json);
        JSONObject days = root.getJSONObject("days");
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("days", null, null);
            for (Iterator<String> it = days.keys(); it.hasNext(); ) {
                String date = it.next();
                ContentValues v = new ContentValues();
                v.put("date", date);
                v.put("data", days.getJSONObject(date).toString());
                db.insertOrThrow("days", null, v);
            }
            ContentValues m = new ContentValues();
            m.put("key", "settings");
            m.put("value", root.getJSONObject("settings").toString());
            db.insertWithOnConflict("meta", null, m, SQLiteDatabase.CONFLICT_REPLACE);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }
}
