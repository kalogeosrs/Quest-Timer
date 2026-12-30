package com.questtimer;

import com.google.gson.Gson;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

// Talks to the community server. Only called when the player has turned sharing on.
@Slf4j
class CommunityClient
{
    private static final String SERVER = "https://quest-timer-api.fortuknit.workers.dev";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    static class Stats
    {
        int count;
        int average;    // seconds (the median)
        Integer record; // seconds
        Double top;     // your "top x%"
        Integer position; // 1 is fastest
        String rank;
    }

    private static class StatsResponse
    {
        Map<String, Stats> quests;
    }

    private static class Submission
    {
        String quest;
        String player;
        long seconds;
    }

    @Inject private OkHttpClient http;
    @Inject private Gson gson;

    void submit(String quest, String player, long seconds, Runnable done)
    {
        Submission body = new Submission();
        body.quest = quest;
        body.player = player;
        body.seconds = seconds;
        Request request = new Request.Builder()
            .url(SERVER + "/time")
            .post(RequestBody.create(JSON, gson.toJson(body)))
            .build();
        send(request, text -> done.run());
    }

    void fetch(String player, Consumer<Map<String, Stats>> result)
    {
        HttpUrl.Builder url = HttpUrl.parse(SERVER + "/stats").newBuilder();
        if (player != null)
        {
            url.addQueryParameter("player", player);
        }
        send(new Request.Builder().url(url.build()).build(), text ->
        {
            StatsResponse response = gson.fromJson(text, StatsResponse.class);
            result.accept(response == null || response.quests == null ? new HashMap<>() : response.quests);
        });
    }

    private void send(Request request, Consumer<String> success)
    {
        http.newCall(request).enqueue(new Callback()
        {
            @Override
            public void onFailure(Call call, IOException e)
            {
                log.debug("Quest Timer server unreachable", e);
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException
            {
                try (Response r = response)
                {
                    if (r.isSuccessful() && r.body() != null)
                    {
                        success.accept(r.body().string());
                    }
                }
                catch (RuntimeException e)
                {
                    log.debug("Bad reply from Quest Timer server", e);
                }
            }
        });
    }
}
