package net.xiaoyu233.fml.reload.utils;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import net.minecraft.Packet;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.util.Constants;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** The loader extension following MITE's login packet. Uses the game's string encoding. */
public record LoginPayload(JsonArray mods, List<String> signatures) {
    public static LoginPayload local() {
        // Older peers compare IDs literally. Keep the legacy ID on the wire only.
        JsonArray mods = FishLoader.getModsJson().getAsJsonArray();
        for (JsonElement entry : mods) {
            var mod = entry.getAsJsonObject();
            if (Constants.MOD_ID.equals(mod.get("modId").getAsString())) {
                mod.addProperty("modId", Constants.LEGACY_MOD_ID);
                break;
            }
        }
        return new LoginPayload(mods, new ArrayList<>(List.of(Constants.LOGIN_SIGNATURE)));
    }

    public static LoginPayload read(DataInput input) throws IOException {
        JsonElement mods;
        try {
            mods = JsonParser.parseString(Packet.readString(input, Short.MAX_VALUE));
        } catch (JsonParseException e) {
            throw new IOException("Invalid login mod list", e);
        }
        if (!mods.isJsonArray()) throw new IOException("Expected a login mod array");

        int count = input.readInt();
        if (count < 0) throw new IOException("Negative login signature count");
        List<String> signatures = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            signatures.add(Packet.readString(input, 255));
        }
        return new LoginPayload(mods.getAsJsonArray(), signatures);
    }

    public void write(DataOutput output) throws IOException {
        Packet.writeString(mods.toString(), output);
        output.writeInt(signatures.size());
        for (String signature : signatures) Packet.writeString(signature, output);
    }
}
