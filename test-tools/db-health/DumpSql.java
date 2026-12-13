import java.lang.reflect.*;
public class DumpSql {
    public static void main(String[] args) throws Exception {
        for (String name : args) {
            Class<?> c = Class.forName(name, true, DumpSql.class.getClassLoader());
            for (Field f : c.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) || f.getType() != String.class) continue;
                f.setAccessible(true);
                String v = (String) f.get(null);
                if (v == null) continue;
                String l = v.toLowerCase();
                if (!(l.contains("select ") || l.contains("update ") || l.contains("insert ") || l.contains("delete "))) continue;
                System.out.println("=== " + c.getSimpleName() + "." + f.getName());
                System.out.println(v.strip());
            }
        }
    }
}
