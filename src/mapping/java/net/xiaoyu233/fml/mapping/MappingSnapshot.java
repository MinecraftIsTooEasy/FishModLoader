package net.xiaoyu233.fml.mapping;

import com.google.common.hash.Hasher;
import com.google.common.hash.Hashing;
import net.fabricmc.tinyremapper.IMappingProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** A reader-backed provider can only be consumed once. Replay exactly the mappings we keyed. */
final class MappingSnapshot implements IMappingProvider, IMappingProvider.MappingAcceptor {
    private final List<Consumer<MappingAcceptor>> entries = new ArrayList<>();
    private final Hasher hash = Hashing.sha256().newHasher();
    final String fingerprint;

    MappingSnapshot(IMappingProvider provider) {
        provider.load(this);
        fingerprint = hash.hash().toString();
    }

    @Override
    public void load(MappingAcceptor target) {
        entries.forEach(entry -> entry.accept(target));
    }

    private void text(String value) {
        if (value == null) hash.putInt(-1);
        else hash.putInt(value.length()).putUnencodedChars(value);
    }

    private Member member(char kind, Member source, String target) {
        hash.putChar(kind);
        text(source.owner);
        text(source.name);
        text(source.desc);
        text(target);
        return new Member(source.owner, source.name, source.desc);
    }

    @Override
    public void acceptClass(String source, String target) {
        hash.putChar('c');
        text(source);
        text(target);
        entries.add(out -> out.acceptClass(source, target));
    }

    @Override
    public void acceptField(Member field, String target) {
        Member copy = member('f', field, target);
        entries.add(out -> out.acceptField(copy, target));
    }

    @Override
    public void acceptMethod(Member method, String target) {
        Member copy = member('m', method, target);
        entries.add(out -> out.acceptMethod(copy, target));
    }

    @Override
    public void acceptMethodArg(Member method, int index, String target) {
        Member copy = member('a', method, target);
        hash.putInt(index);
        entries.add(out -> out.acceptMethodArg(copy, index, target));
    }

    @Override
    public void acceptMethodVar(Member method, int index, int start, int row, String target) {
        Member copy = member('v', method, target);
        hash.putInt(index).putInt(start).putInt(row);
        entries.add(out -> out.acceptMethodVar(copy, index, start, row, target));
    }
}
