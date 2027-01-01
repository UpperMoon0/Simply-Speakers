package com.nstut.simplyspeakers.forge;

import net.minecraft.launchwrapper.IClassTransformer;
import org.objectweb.asm.*;

/** Suspend owned AL handles before vanilla destroys them and resume after successful startup. */
public final class AudioTransformer implements IClassTransformer {
    private static final String MANAGER = "net.minecraft.client.audio.SoundManager";
    private static final String CLIENT = "com/nstut/simplyspeakers/client/LegacyClient";

    @Override
    public byte[] transform(String name, String transformed, byte[] bytes) {
        boolean manager = MANAGER.equals(transformed);
        if (bytes == null || (!manager && !(MANAGER + "$1").equals(transformed))) return bytes;

        ClassReader reader = new ClassReader(bytes);
        // Java 11+ nestmates can write private fields directly. Forge 1.12 ships ASM 5,
        // so only request ASM 7 on runtimes that already read nestmate class files.
        boolean modern = reader.readUnsignedShort(6) >= 55;
        if (!manager && !modern) return bytes;
        int visitorApi = modern ? 7 << 16 : Opcodes.ASM5;
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        boolean[] patched = {false, false};
        boolean[] loaderMember = {false};
        reader.accept(new ClassVisitor(visitorApi, writer) {
            @Override
            public void visitInnerClass(String inner, String outer, String simple, int flags) {
                if (inner.equals(MANAGER.replace('.', '/') + "$1")) loaderMember[0] = true;
                super.visitInnerClass(inner, outer, simple, flags);
            }

            @Override
            public MethodVisitor visitMethod(int access, String method, String desc, String signature, String[] exceptions) {
                MethodVisitor delegate = super.visitMethod(access, method, desc, signature, exceptions);
                if (manager && ("unloadSoundSystem".equals(method) || "func_148613_b".equals(method)) && "()V".equals(desc)) {
                    patched[0] = true;
                    return new MethodVisitor(visitorApi, delegate) {
                        @Override public void visitCode() {
                            super.visitCode();
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, CLIENT, "contextDestroying", "()V", false);
                        }
                    };
                }
                boolean accessor = manager && (access & Opcodes.ACC_STATIC) != 0 && desc.endsWith(";Z)Z");
                boolean loader = !manager && "run".equals(method) && "()V".equals(desc);
                if (!accessor && !loader) return delegate;
                return new MethodVisitor(visitorApi, delegate) {
                    @Override public void visitFieldInsn(int opcode, String owner, String field, String type) {
                        boolean loaded = opcode == Opcodes.PUTFIELD && MANAGER.replace('.', '/').equals(owner)
                                && ("loaded".equals(field) || "field_148617_f".equals(field)) && "Z".equals(type);
                        // Retain the actual boolean beneath the receiver/value pair until the write succeeds.
                        if (loaded) super.visitInsn(Opcodes.DUP_X1);
                        super.visitFieldInsn(opcode, owner, field, type);
                        if (loaded) {
                            patched[1] = true;
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, CLIENT, "contextReady", "(Z)V", false);
                        }
                    }
                };
            }
        }, 0);
        if (manager && (!patched[0] || (!patched[1] && !(modern && loaderMember[0]))))
            throw new IllegalStateException("Unsupported SoundManager layout: unload=" + patched[0] + ", readiness=" + patched[1]);
        if (!manager && !patched[1])
            throw new IllegalStateException("Missing SoundManager$1 readiness write");
        return writer.toByteArray();
    }
}
