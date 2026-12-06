package com.qoriva.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

class LocalStore(context: Context) : SQLiteOpenHelper(context, "qoriva_local.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE chats(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, created_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE messages(id INTEGER PRIMARY KEY AUTOINCREMENT, chat_id INTEGER NOT NULL, role TEXT NOT NULL, content TEXT NOT NULL, created_at INTEGER NOT NULL, FOREIGN KEY(chat_id) REFERENCES chats(id))")
        db.execSQL("CREATE TABLE skills(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, instructions TEXT NOT NULL, enabled INTEGER NOT NULL DEFAULT 1)")
        db.execSQL("PRAGMA foreign_keys=ON")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun createChat(title: String): Long = writableDatabase.insert("chats", null, ContentValues().apply {
        put("title", title.take(80)); put("created_at", System.currentTimeMillis())
    })
    fun addMessage(chatId: Long, role: String, content: String) {
        writableDatabase.insert("messages", null, ContentValues().apply {
            put("chat_id", chatId); put("role", role); put("content", content); put("created_at", System.currentTimeMillis())
        })
    }
    fun recentMessages(chatId: Long, limit: Int = 12): JSONArray {
        val result = JSONArray()
        readableDatabase.rawQuery(
            "SELECT role,content FROM messages WHERE chat_id=? ORDER BY id DESC LIMIT ?",
            arrayOf(chatId.toString(), limit.toString())
        ).use { c ->
            val rows = mutableListOf<JSONObject>()
            while (c.moveToNext()) rows.add(JSONObject().put("role", c.getString(0)).put("content", c.getString(1)))
            rows.asReversed().forEach { result.put(it) }
        }
        return result
    }
    fun listSkills(): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        readableDatabase.rawQuery("SELECT name,instructions FROM skills WHERE enabled=1 ORDER BY id", null).use {
            while (it.moveToNext()) out.add(it.getString(0) to it.getString(1))
        }
        return out
    }
    fun addSkill(name: String, instructions: String) {
        writableDatabase.insert("skills", null, ContentValues().apply {
            put("name", name); put("instructions", instructions); put("enabled", 1)
        })
    }
}
