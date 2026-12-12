package no.beint.thim.gradle;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/** What one class file refers to, read from its constant pool: the build-wide usage checks need nothing else. */
record ClassReferences(String className, Set<Member> methods, Set<Member> fields, Set<String> strings) {
    record Member(String owner, String name) {}

    static ClassReferences read(Path path) throws IOException {
        try (var input = new DataInputStream(new BufferedInputStream(Files.newInputStream(path)))) {
            if (input.readInt() != 0xCAFEBABE) throw new IOException("Invalid class file " + path);
            input.readUnsignedShort();
            input.readUnsignedShort();
            var count = input.readUnsignedShort();
            var tags = new byte[count];
            var entries = new Object[count];
            for (var index = 1; index < count; index++) {
                var tag = input.readUnsignedByte();
                tags[index] = (byte) tag;
                switch (tag) {
                    case 1 -> entries[index] = input.readUTF();
                    case 3, 4 -> input.readInt();
                    case 5, 6 -> {
                        input.readLong();
                        index++;
                    }
                    case 7, 8, 16, 19, 20 -> entries[index] = input.readUnsignedShort();
                    case 9, 10, 11, 12, 17, 18 -> entries[index] = new int[]{input.readUnsignedShort(), input.readUnsignedShort()};
                    case 15 -> {
                        input.readUnsignedByte();
                        input.readUnsignedShort();
                    }
                    default -> throw new IOException("Unsupported constant pool tag " + tag + " in " + path);
                }
            }
            input.readUnsignedShort();
            var thisClass = input.readUnsignedShort();
            var className = className(entries, thisClass);
            var methods = new HashSet<Member>();
            var fields = new HashSet<Member>();
            var strings = new HashSet<String>();
            for (var index = 1; index < count; index++) {
                if (tags[index] == 9 || tags[index] == 10 || tags[index] == 11) {
                    var reference = (int[]) entries[index];
                    var nameAndType = (int[]) entries[reference[1]];
                    var member = new Member(className(entries, reference[0]), (String) entries[nameAndType[0]]);
                    (tags[index] == 9 ? fields : methods).add(member);
                } else if (tags[index] == 1) {
                    strings.add((String) entries[index]);
                } else if (tags[index] == 8) {
                    strings.add((String) entries[(int) entries[index]]);
                }
            }
            return new ClassReferences(className, methods, fields, strings);
        }
    }

    private static String className(Object[] entries, int classIndex) {
        return (String) entries[(int) entries[classIndex]];
    }
}
