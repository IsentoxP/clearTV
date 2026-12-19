import org.objectweb.asm.*;
import java.io.*; import java.util.*; import java.util.zip.*;
/** Adds the few API 24/25 symbols clearTV uses to the API 23 compile-time stubs. */
public class PatchJar implements Opcodes {
  static void m(ClassVisitor v,int acc,String n,String d){ MethodVisitor mv=v.visitMethod(acc,n,d,null,null); mv.visitCode();
    mv.visitTypeInsn(NEW,"java/lang/RuntimeException"); mv.visitInsn(DUP); mv.visitLdcInsn("Stub!");
    mv.visitMethodInsn(INVOKESPECIAL,"java/lang/RuntimeException","<init>","(Ljava/lang/String;)V",false); mv.visitInsn(ATHROW); mv.visitMaxs(3,4); mv.visitEnd(); }
  public static void main(String[] a) throws Exception {
    try(ZipFile in=new ZipFile(a[0]); ZipOutputStream out=new ZipOutputStream(new FileOutputStream(a[1]))){
      for(Enumeration<? extends ZipEntry> e=in.entries();e.hasMoreElements();){ ZipEntry z=e.nextElement(); if(!z.getName().endsWith(".class"))continue;
        byte[] b=in.getInputStream(z).readAllBytes(); String n=z.getName().replace(".class","");
        final String cn=n;
        if(Set.of("android/content/pm/PackageManager","android/graphics/Color","android/media/tv/TvInputManager$TvInputCallback","android/media/tv/TvInputInfo","android/os/UserManager").contains(n)){
          ClassReader r=new ClassReader(b); ClassWriter w=new ClassWriter(0);
          r.accept(new ClassVisitor(ASM9,w){ public void visitEnd(){ switch(cn){
            case "android/content/pm/PackageManager": visitField(ACC_PUBLIC|ACC_STATIC|ACC_FINAL,"MATCH_DISABLED_COMPONENTS","I",null,0x200).visitEnd();
              visitField(ACC_PUBLIC|ACC_STATIC|ACC_FINAL,"MATCH_DISABLED_UNTIL_USED_COMPONENTS","I",null,0x8000).visitEnd(); break;
            case "android/graphics/Color": m(cv,ACC_PUBLIC|ACC_STATIC,"luminance","(I)F"); break;
            case "android/media/tv/TvInputManager$TvInputCallback": m(cv,ACC_PUBLIC,"onInputUpdated","(Ljava/lang/String;)V"); break;
            case "android/media/tv/TvInputInfo": m(cv,ACC_PUBLIC,"isHidden","(Landroid/content/Context;)Z"); m(cv,ACC_PUBLIC,"loadCustomLabel","(Landroid/content/Context;)Ljava/lang/CharSequence;"); break;
            case "android/os/UserManager": m(cv,ACC_PUBLIC,"isUserUnlocked","()Z"); break; }
            super.visitEnd(); } },0); b=w.toByteArray(); }
        out.putNextEntry(new ZipEntry(z.getName())); out.write(b); out.closeEntry(); } } } }
