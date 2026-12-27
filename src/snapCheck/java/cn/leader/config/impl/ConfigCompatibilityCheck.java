package cn.leader.config.impl;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

public final class ConfigCompatibilityCheck {
    public static void main(String[] args) throws Exception {
        String profile = """
                {"网易云音乐":{"values":{"音量":75}},
                 "Velocity":{"values":{"Delay":true}},
                 "FastWeb":{"values":{"Mode":0.6}}}
                """;
        for (Charset charset : new Charset[]{StandardCharsets.UTF_8, Charset.forName("GBK"), StandardCharsets.UTF_16}) {
            check(profile.equals(ModuleConfig.decode(profile.getBytes(charset))), charset.name());
        }
        check(profile.equals(ModuleConfig.decode(("\uFEFF" + profile).getBytes(StandardCharsets.UTF_8))), "UTF-8 BOM");

        JsonObject data = object(profile);
        ModuleConfig.migrateNumber(data, "FastWeb", "Mode", "Motion Speed");
        ModuleConfig.migrateNumber(data, "Velocity", "Delay", "Apply Delay");
        var web = data.getAsJsonObject("FastWeb").getAsJsonObject("values");
        check(!web.has("Mode") && web.get("Motion Speed").getAsFloat() == .6F, "numeric FastWeb mode");
        var velocity = data.getAsJsonObject("Velocity").getAsJsonObject("values");
        check(velocity.get("Delay").getAsBoolean() && !velocity.has("Apply Delay"), "boolean delay");
        velocity.addProperty("Delay", 4);
        ModuleConfig.migrateNumber(data, "Velocity", "Delay", "Apply Delay");
        check(!velocity.has("Delay") && velocity.get("Apply Delay").getAsInt() == 4, "numeric delay");

        JsonObject schema = object("""
                {"key":-1,"enabled":false,"values":{"Mode":"Normal","Speed":1.0}}
                """);
        JsonObject old = object("""
                {"key":"70","enabled":"true","values":{"Mode":{},"Speed":"0.5","Removed":true}}
                """);
        check(ModuleConfig.filter(schema, old), "read partial profile");
        check(old.get("key").getAsInt() == 70 && old.get("enabled").getAsBoolean(), "key and state");
        var values = old.getAsJsonObject("values");
        check(!values.has("Mode") && values.get("Speed").getAsFloat() == .5F, "skip incompatible field");
        check(!ModuleConfig.filter(schema, object("{\"key\":null,\"values\":false}")), "reject unusable profile");
        System.out.println("Config compatibility checks passed");
    }

    private static JsonObject object(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }
}
