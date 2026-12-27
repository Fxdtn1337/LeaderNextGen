package cn.leader.config.impl;

import cn.leader.ui.hud.Drag;
import com.google.gson.*;
import cn.leader.config.Config;
import cn.leader.module.Module;
import cn.leader.module.impl.visual.HUD;
import cn.leader.module.impl.visual.MaterialBar;
import cn.leader.module.value.Value;
import cn.leader.module.value.impl.*;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

public final class ModuleConfig extends Config {
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    public ModuleConfig() {
        this("default");
    }

    public ModuleConfig(final String name) {
        super(name);
    }

    @Override
    public void save() throws IOException {
        var file = getFile().toPath();
        if (Files.isSymbolicLink(file)) throw new IOException("不能写入链接文件");
        Files.createDirectories(file.getParent());
        var temp = Files.createTempFile(file.getParent(), "profile-", ".tmp");
        try {
            Files.writeString(temp, gson.toJson(snapshot()));
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private JsonObject snapshot() {
        final JsonObject jsonObject = new JsonObject();

        for (final Module module : instance.getModuleManager().getModuleMap().values()) {
            final JsonObject moduleObject = new JsonObject();
            moduleObject.addProperty("enabled", module.isEnabled());
            moduleObject.addProperty("key", module.getKey());

            if (module instanceof Drag drag) {
                moduleObject.addProperty("percentX", drag.percentX);
                moduleObject.addProperty("percentY", drag.percentY);
                if (drag.monolithPosition() != null) {
                    JsonObject position = new JsonObject();
                    position.addProperty("percentX", drag.monolithPosition().x());
                    position.addProperty("percentY", drag.monolithPosition().y());
                    moduleObject.add("monolithPosition", position);
                }
            }
            if (module instanceof HUD hud) {
                JsonObject layout = new JsonObject();
                for (var item : hud.raindropItems) {
                    JsonObject position = new JsonObject();
                    position.addProperty("percentX", item.percentX);
                    position.addProperty("percentY", item.percentY);
                    layout.add(item.getName(), position);
                }
                moduleObject.add("raindropLayout", layout);
                JsonObject keys = new JsonObject();
                keys.addProperty("percentX", hud.keybinds.percentX);
                keys.addProperty("percentY", hud.keybinds.percentY);
                moduleObject.add("monolithKeybinds", keys);
            }

            if (!module.getValues().isEmpty()) {
                moduleObject.add("values", this.serializeValues(module));
            }
            jsonObject.add(module.getName(), moduleObject);
        }
        return jsonObject;
    }

    @Override
    public void load() throws IOException {
        var file = getFile().toPath();
        if (Files.isSymbolicLink(file)) throw new IOException("不能加载链接文件");
        JsonObject data;
        try {
            data = JsonParser.parseString(decode(Files.readAllBytes(file))).getAsJsonObject();
        } catch (CharacterCodingException ex) {
            throw new IOException("配置编码无法识别 " + getName(), ex);
        } catch (JsonParseException | IllegalStateException ex) {
            throw new IOException("配置文件格式错误 " + getName(), ex);
        }
        // Older profiles stored two distinct settings under each of these names.
        migrateNumber(data, "Velocity", "Delay", "Apply Delay");
        migrateNumber(data, "FastWeb", "Mode", "Motion Speed");
        // Only apply compatible fields. A setting may have changed type or
        // disappeared since a named profile was saved.
        JsonObject before = snapshot();
        boolean known = false;
        for (String key : before.keySet()) {
            if (!data.has(key)) continue;
            if (!(data.get(key) instanceof JsonObject module)) {
                data.remove(key);
                continue;
            }
            known |= filter(before.getAsJsonObject(key), module);
        }
        if (!known) throw new IOException("配置中没有可识别的模块");
        try {
            apply(data);
        } catch (RuntimeException ex) {
            apply(before);
            throw new IOException("无法应用配置 " + getName(), ex);
        }
    }

    static void migrateNumber(JsonObject data, String module, String oldName, String newName) {
        if (data.get(module) instanceof JsonObject entry && entry.get("values") instanceof JsonObject values
                && values.get(oldName) instanceof JsonPrimitive old && old.isNumber()) {
            if (!values.has(newName)) values.add(newName, old);
            values.remove(oldName);
        }
    }

    static String decode(byte[] bytes) throws CharacterCodingException {
        if (bytes.length >= 2 && ((bytes[0] == -1 && bytes[1] == -2) || (bytes[0] == -2 && bytes[1] == -1))) {
            return StandardCharsets.UTF_16.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        }
        try {
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        } catch (CharacterCodingException invalidUtf8) {
            // Old PrintWriter/FileReader builds used the Windows system encoding.
            return Charset.forName("GB18030").newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        }
    }

    static boolean filter(JsonObject schema, JsonObject data) {
        boolean matched = false;
        for (String key : schema.keySet()) {
            if (!data.has(key)) continue;
            JsonElement expected = schema.get(key), actual = data.get(key);
            if (expected instanceof JsonObject fields && actual instanceof JsonObject object) {
                matched |= filter(fields, object);
                continue;
            }
            if (expected instanceof JsonPrimitive type && actual instanceof JsonPrimitive value) {
                String text = value.getAsString();
                if (type.isBoolean() && ("true".equalsIgnoreCase(text) || "false".equalsIgnoreCase(text))) {
                    data.addProperty(key, Boolean.parseBoolean(text));
                    matched = true;
                    continue;
                }
                if (type.isString() && value.isString()) {
                    matched = true;
                    continue;
                }
                if (type.isNumber()) {
                    try {
                        if (Float.isFinite(value.getAsFloat())) {
                            if (value.isString()) data.addProperty(key, value.getAsBigDecimal());
                            matched = true;
                            continue;
                        }
                    } catch (NumberFormatException ignored) {
                        // Leave the current value intact.
                    }
                }
            }
            data.remove(key);
        }
        return matched;
    }

    private void apply(JsonObject jsonObject) {
        for (final Module module : instance.getModuleManager().getModuleMap().values()) {
            if (!jsonObject.has(module.getName())) {
                if (module instanceof MaterialBar && jsonObject.get("HUD") instanceof JsonObject hud) {
                    // Migrate the old resource selection and anchor, never its implicit enabled state.
                    JsonObject bar = new JsonObject();
                    if (hud.get("raindropLayout") instanceof JsonObject layout
                            && layout.get("Materials") instanceof JsonObject position) {
                        if (position.has("percentX")) bar.add("percentX", position.get("percentX"));
                        if (position.has("percentY")) bar.add("percentY", position.get("percentY"));
                    }
                    if (hud.get("values") instanceof JsonObject values) bar.add("values", values);
                    bar.addProperty("enabled", false);
                    deserializeModule(module, bar);
                }
                continue;
            }

            final JsonObject moduleObject = jsonObject.getAsJsonObject(module.getName());
            this.deserializeModule(module, moduleObject);
        }
    }

    private JsonObject serializeValues(final Module module) {
        final JsonObject valuesObject = new JsonObject();
        for (final Value value : module.getValues()) {
            switch (value) {
                case BoolValue bool -> valuesObject.addProperty(bool.getName(), bool.getValue());
                case NumberValue num -> valuesObject.addProperty(num.getName(), num.getValue());
                case ModeValue mode -> valuesObject.addProperty(mode.getName(), mode.getValue());
                case ColorValue color -> valuesObject.addProperty(color.getName(), color.getValue().getRGB());
                case MultiBoolValue multi -> {
                    final JsonObject multiObject = new JsonObject();
                    for (final BoolValue child : multi.getValues()) {
                        multiObject.addProperty(child.getName(), child.getValue());
                    }
                    valuesObject.add(multi.getName(), multiObject);
                }
                default -> {}
            }
        }
        return valuesObject;
    }

    private static void loadPosition(Drag drag, JsonObject position) {
        if (position.has("percentX")) drag.percentX = position.get("percentX").getAsFloat();
        if (position.has("percentY")) drag.percentY = position.get("percentY").getAsFloat();
    }

    private void deserializeModule(final Module module, final JsonObject moduleObject) {
        if (moduleObject.has("key")) {
            module.setKey(moduleObject.get("key").getAsInt());
        }

        if (module instanceof Drag drag) {
            loadPosition(drag, moduleObject);
            if (drag.monolithPosition() != null && moduleObject.get("monolithPosition") instanceof JsonObject pos
                    && pos.has("percentX") && pos.has("percentY")) {
                drag.setMonolithPosition(pos.get("percentX").getAsFloat(), pos.get("percentY").getAsFloat());
            }
        }
        if (module instanceof HUD hud && moduleObject.get("monolithKeybinds") instanceof JsonObject keys) {
            loadPosition(hud.keybinds, keys);
        }
        if (module instanceof HUD hud && moduleObject.get("raindropLayout") instanceof JsonObject layout) {
            for (var item : hud.raindropItems) {
                if (layout.get(item.getName()) instanceof JsonObject pos) loadPosition(item, pos);
            }
        }

        if (moduleObject.has("values") && !module.getValues().isEmpty()) {
            final JsonObject valuesObject = moduleObject.getAsJsonObject("values");
            for (final Value value : module.getValues()) {
                if (!valuesObject.has(value.getName())) {
                    continue;
                }
                final JsonElement element = valuesObject.get(value.getName());
                switch (value) {
                    case BoolValue bool -> bool.setValue(element.getAsBoolean());
                    case NumberValue num -> num.setValue(element.getAsFloat());
                    case ModeValue mode -> mode.setValue(element.getAsString());
                    case ColorValue color -> color.setValue(new java.awt.Color(element.getAsInt()));
                    case MultiBoolValue multi when element.isJsonObject() -> {
                        final JsonObject multiObject = element.getAsJsonObject();
                        for (final BoolValue child : multi.getValues()) {
                            if (multiObject.has(child.getName())) {
                                child.setValue(multiObject.get(child.getName()).getAsBoolean());
                            }
                        }
                    }
                    default -> {}
                }
            }
        }
        if (moduleObject.has("enabled")) module.setEnabled(moduleObject.get("enabled").getAsBoolean());
    }
}
