package smoke;

import net.minecraft.Packet97MultiBlockChange;
import net.xiaoyu233.fml.reload.utils.MultiBlockChanges;

import java.io.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

final class MultiBlockProbe {
    private record Change(int x, int y, int z, int id, int metadata) {}

    static void verify() throws IOException {
        Change low = new Change(-32, 255, 49, 255, 1);
        roundTrip(new short[]{0x01ff, 0x0000}, new byte[]{0, -1, 1, -1, 1, 0, 0, 0, 0, 0},
                List.of(low, new Change(-32, 0, 48, 0, 0)));
        roundTrip(new short[]{0x01ff, 0x1200, (short) 0xffff, 0x01ff},
                new byte[]{0, -1, 1, 0, -1, 1, 1, 0, 2, 1, 0, 2, 15, -1, 15, 15, -1, 15, 0, -1, 1, 0, -1, 1},
                List.of(low, new Change(-31, 0, 50, 256, 2), new Change(-17, 255, 63, 4095, 15), low));

        short[] repeated = new short[64];
        Arrays.fill(repeated, (short) 0xffff);
        byte[] payload = new byte[6 * repeated.length];
        for (int i = 0; i < payload.length; i += 6) {
            payload[i] = payload[i + 2] = payload[i + 3] = payload[i + 5] = 15;
            payload[i + 1] = payload[i + 4] = -1;
        }
        int wireSize = roundTrip(repeated, payload, Collections.nCopies(repeated.length, new Change(-17, 255, 63, 4095, 15)));
        if (wireSize >= payload.length) throw new AssertionError("Packet97 compression was not exercised");

        MultiBlockChanges.Update unexpected = (x, y, z, id, meta) -> { throw new AssertionError("Partial update"); };
        MultiBlockChanges.decode(null, 1, 0, 0, unexpected);
        MultiBlockChanges.decode(new byte[0], 0, 0, 0, unexpected);
        for (int length : new int[]{0, 5, 9, 11, 13, 14}) {
            MultiBlockChanges.decode(new byte[length], 2, 0, 0, unexpected);
        }
    }

    private static int roundTrip(short[] coords, byte[] expected, List<Change> changes) throws IOException {
        var packet = new Packet97MultiBlockChange(-2, 3, coords, coords.length, null);
        if (!Arrays.equals(packet.getBytes(), expected)) {
            throw new AssertionError("Packet97 payload " + Arrays.toString(packet.getBytes()));
        }
        packet.compressPayload();
        var output = new ByteArrayOutputStream();
        packet.writePacketData(new DataOutputStream(output));
        var received = new Packet97MultiBlockChange();
        var input = new DataInputStream(new ByteArrayInputStream(output.toByteArray()));
        received.readPacketData(input);
        var actual = new ArrayList<Change>();
        MultiBlockChanges.decode(received.getBytes(), received.num_blocks, received.chunk_x, received.chunk_z,
                (x, y, z, id, meta) -> actual.add(new Change(x, y, z, id, meta)));
        if (input.available() != 0 || !actual.equals(changes)) throw new AssertionError("Packet97 decoded " + actual);
        return output.size();
    }
}
