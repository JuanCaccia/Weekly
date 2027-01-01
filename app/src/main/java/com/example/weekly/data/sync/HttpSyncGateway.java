package com.example.weekly.data.sync;

import com.example.weekly.domain.TaskReminder;
import com.example.weekly.domain.sync.SyncAuthProvider;
import com.example.weekly.domain.sync.SyncGateway;
import com.example.weekly.domain.sync.SyncModels;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Adaptador HTTP para SyncGateway utilizando OkHttp y org.json.
 * Se comunica con POST {baseUrl}/api/v1/sync enviando Bearer Token.
 */
public class HttpSyncGateway implements SyncGateway {

    private static final MediaType JSON_MEDIA_TYPE = MediaType.get("application/json; charset=utf-8");

    private final OkHttpClient client;
    private final SyncAuthProvider authProvider;

    public HttpSyncGateway(OkHttpClient client, SyncAuthProvider authProvider) {
        this.client = client;
        this.authProvider = authProvider;
    }

    @Override
    public SyncModels.SyncResponse sync(SyncModels.SyncRequest syncRequest) throws IOException {
        if (!authProvider.isConfigured()) {
            throw new IOException("Sincronización no configurada (falta URL o Token).");
        }

        String endpoint = authProvider.getBaseUrl() + "/api/v1/sync";
        String payloadJson;
        try {
            payloadJson = serializeRequest(syncRequest).toString();
        } catch (JSONException e) {
            throw new IOException("Error serializando payload de sincronización", e);
        }

        Request httpRequest = new Request.Builder()
                .url(endpoint)
                .header("Authorization", "Bearer " + authProvider.getBearerToken())
                .header("Accept", "application/json")
                .post(RequestBody.create(payloadJson, JSON_MEDIA_TYPE))
                .build();

        try (Response response = client.newCall(httpRequest).execute()) {
            ResponseBody responseBody = response.body();
            String bodyText = responseBody != null ? responseBody.string() : "";

            if (!response.isSuccessful()) {
                if (response.code() == 401) {
                    throw new IOException("Token inválido o no autorizado (HTTP 401).");
                }
                throw new IOException("Error del servidor (" + response.code() + "): " + bodyText);
            }

            try {
                return parseResponse(new JSONObject(bodyText));
            } catch (JSONException e) {
                throw new IOException("Respuesta JSON inválida del servidor de sync", e);
            }
        }
    }

    static JSONObject serializeRequest(SyncModels.SyncRequest req) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("since", req.since);

        JSONObject changes = new JSONObject();
        JSONArray tasksArr = new JSONArray();
        if (req.changes != null && req.changes.tasks != null) {
            for (SyncModels.SyncTaskDto t : req.changes.tasks) {
                JSONObject obj = new JSONObject();
                obj.put("syncId", t.syncId);
                obj.put("title", t.title != null ? t.title : "");
                obj.put("isCompleted", t.isCompleted);
                obj.put("priority", t.priority != null ? t.priority : JSONObject.NULL);
                obj.put("deadline", t.deadline != null ? t.deadline : JSONObject.NULL);
                obj.put("hasTimeBlock", t.hasTimeBlock);
                obj.put("startTime", t.startTime != null ? t.startTime : JSONObject.NULL);
                obj.put("endTime", t.endTime != null ? t.endTime : JSONObject.NULL);
                obj.put("isTemplate", t.isTemplate);
                obj.put("dayOfWeek", t.dayOfWeek != null ? t.dayOfWeek : JSONObject.NULL);
                obj.put("reprogrammedCount", t.reprogrammedCount);
                obj.put("hasCollision", t.hasCollision);
                obj.put("isEvent", t.isEvent);
                obj.put("isImportant", t.isImportant);
                obj.put("importantColor", t.importantColor != null ? t.importantColor : JSONObject.NULL);

                JSONArray remArr = new JSONArray();
                if (t.reminders != null) {
                    for (TaskReminder r : t.reminders) {
                        JSONObject rObj = new JSONObject();
                        rObj.put("minutesBefore", r.minutesBefore != null ? r.minutesBefore : JSONObject.NULL);
                        rObj.put("dayOfWeek", r.dayOfWeek != null ? r.dayOfWeek : JSONObject.NULL);
                        rObj.put("specificTime", r.specificTime != null ? r.specificTime : JSONObject.NULL);
                        rObj.put("specificDate", r.specificDate != null ? r.specificDate : JSONObject.NULL);
                        remArr.put(rObj);
                    }
                }
                obj.put("reminders", remArr);
                obj.put("updatedAt", t.updatedAt);
                obj.put("deletedAt", t.deletedAt != null ? t.deletedAt : JSONObject.NULL);
                tasksArr.put(obj);
            }
        }
        changes.put("tasks", tasksArr);

        JSONArray headersArr = new JSONArray();
        if (req.changes != null && req.changes.spleetHeaders != null) {
            for (SyncModels.SyncSpleetHeaderDto h : req.changes.spleetHeaders) {
                JSONObject obj = new JSONObject();
                obj.put("syncId", h.syncId);
                obj.put("name", h.name != null ? h.name : "");
                obj.put("updatedAt", h.updatedAt);
                obj.put("deletedAt", h.deletedAt != null ? h.deletedAt : JSONObject.NULL);
                headersArr.put(obj);
            }
        }
        changes.put("spleetHeaders", headersArr);

        JSONArray spleetTasksArr = new JSONArray();
        if (req.changes != null && req.changes.spleetTasks != null) {
            for (SyncModels.SyncSpleetTaskDto st : req.changes.spleetTasks) {
                JSONObject obj = new JSONObject();
                obj.put("syncId", st.syncId);
                obj.put("headerSyncId", st.headerSyncId);
                obj.put("title", st.title != null ? st.title : "");
                obj.put("priority", st.priority != null ? st.priority : JSONObject.NULL);
                obj.put("hasTimeBlock", st.hasTimeBlock);
                obj.put("startTime", st.startTime != null ? st.startTime : JSONObject.NULL);
                obj.put("endTime", st.endTime != null ? st.endTime : JSONObject.NULL);
                obj.put("dayOfWeek", st.dayOfWeek);
                obj.put("isEvent", st.isEvent);
                obj.put("isImportant", st.isImportant);
                obj.put("updatedAt", st.updatedAt);
                obj.put("deletedAt", st.deletedAt != null ? st.deletedAt : JSONObject.NULL);
                spleetTasksArr.put(obj);
            }
        }
        changes.put("spleetTasks", spleetTasksArr);

        root.put("changes", changes);
        return root;
    }

    static SyncModels.SyncResponse parseResponse(JSONObject root) throws JSONException {
        SyncModels.SyncResponse res = new SyncModels.SyncResponse();
        res.serverTime = root.optLong("serverTime", System.currentTimeMillis());

        JSONObject changesObj = root.optJSONObject("changes");
        if (changesObj == null) {
            return res;
        }

        JSONArray tasksArr = changesObj.optJSONArray("tasks");
        if (tasksArr != null) {
            for (int i = 0; i < tasksArr.length(); i++) {
                JSONObject obj = tasksArr.getJSONObject(i);
                SyncModels.SyncTaskDto dto = new SyncModels.SyncTaskDto();
                dto.syncId = obj.getString("syncId");
                dto.title = obj.optString("title", "");
                dto.isCompleted = obj.optBoolean("isCompleted", false);
                dto.priority = optNullableString(obj, "priority");
                dto.deadline = optNullableString(obj, "deadline");
                dto.hasTimeBlock = obj.optBoolean("hasTimeBlock", false);
                dto.startTime = optNullableString(obj, "startTime");
                dto.endTime = optNullableString(obj, "endTime");
                dto.isTemplate = obj.optBoolean("isTemplate", false);
                dto.dayOfWeek = optNullableInt(obj, "dayOfWeek");
                dto.reprogrammedCount = obj.optInt("reprogrammedCount", 0);
                dto.hasCollision = obj.optBoolean("hasCollision", false);
                dto.isEvent = obj.optBoolean("isEvent", false);
                dto.isImportant = obj.optBoolean("isImportant", false);
                dto.importantColor = optNullableString(obj, "importantColor");
                dto.updatedAt = obj.optLong("updatedAt", 0L);
                dto.deletedAt = optNullableLong(obj, "deletedAt");

                List<TaskReminder> reminders = new ArrayList<>();
                JSONArray remArr = obj.optJSONArray("reminders");
                if (remArr != null) {
                    for (int j = 0; j < remArr.length(); j++) {
                        JSONObject rObj = remArr.getJSONObject(j);
                        TaskReminder r = new TaskReminder();
                        r.minutesBefore = optNullableInt(rObj, "minutesBefore");
                        r.dayOfWeek = optNullableInt(rObj, "dayOfWeek");
                        r.specificTime = optNullableString(rObj, "specificTime");
                        r.specificDate = optNullableString(rObj, "specificDate");
                        reminders.add(r);
                    }
                }
                dto.reminders = reminders;
                res.changes.tasks.add(dto);
            }
        }

        JSONArray headersArr = changesObj.optJSONArray("spleetHeaders");
        if (headersArr != null) {
            for (int i = 0; i < headersArr.length(); i++) {
                JSONObject obj = headersArr.getJSONObject(i);
                SyncModels.SyncSpleetHeaderDto dto = new SyncModels.SyncSpleetHeaderDto();
                dto.syncId = obj.getString("syncId");
                dto.name = obj.optString("name", "");
                dto.updatedAt = obj.optLong("updatedAt", 0L);
                dto.deletedAt = optNullableLong(obj, "deletedAt");
                res.changes.spleetHeaders.add(dto);
            }
        }

        JSONArray spleetTasksArr = changesObj.optJSONArray("spleetTasks");
        if (spleetTasksArr != null) {
            for (int i = 0; i < spleetTasksArr.length(); i++) {
                JSONObject obj = spleetTasksArr.getJSONObject(i);
                SyncModels.SyncSpleetTaskDto dto = new SyncModels.SyncSpleetTaskDto();
                dto.syncId = obj.getString("syncId");
                dto.headerSyncId = obj.getString("headerSyncId");
                dto.title = obj.optString("title", "");
                dto.priority = optNullableString(obj, "priority");
                dto.hasTimeBlock = obj.optBoolean("hasTimeBlock", false);
                dto.startTime = optNullableString(obj, "startTime");
                dto.endTime = optNullableString(obj, "endTime");
                dto.dayOfWeek = obj.optInt("dayOfWeek", 1);
                dto.isEvent = obj.optBoolean("isEvent", false);
                dto.isImportant = obj.optBoolean("isImportant", false);
                dto.updatedAt = obj.optLong("updatedAt", 0L);
                dto.deletedAt = optNullableLong(obj, "deletedAt");
                res.changes.spleetTasks.add(dto);
            }
        }

        return res;
    }

    private static String optNullableString(JSONObject obj, String key) {
        return obj.isNull(key) ? null : obj.optString(key, null);
    }

    private static Integer optNullableInt(JSONObject obj, String key) {
        return obj.isNull(key) ? null : obj.optInt(key);
    }

    private static Long optNullableLong(JSONObject obj, String key) {
        return obj.isNull(key) ? null : obj.optLong(key);
    }
}
