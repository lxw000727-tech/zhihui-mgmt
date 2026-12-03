package cn.iocoder.yudao.module.system.framework.sensitive;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.List;

/**
 * Excel 导出脱敏：与 JSON 序列化共用 {@link SensitiveAmount} 注解与角色口径。
 */
public final class SensitiveFieldMasker {

    private SensitiveFieldMasker() {
    }

    public static <T> List<T> mask(List<T> list) {
        if (list == null) {
            return null;
        }
        list.forEach(SensitiveFieldMasker::maskObject);
        return list;
    }

    private static void maskObject(Object object) {
        if (object == null) {
            return;
        }
        Class<?> clazz = object.getClass();
        while (clazz != null && clazz != Object.class) {
            for (Field field : clazz.getDeclaredFields()) {
                try {
                    field.setAccessible(true);
                    Object value = field.get(object);
                    SensitiveAmount annotation = field.getAnnotation(SensitiveAmount.class);
                    if (annotation != null && value != null
                            && !SensitiveAmountSerializer.canView(annotation.value())) {
                        field.set(object, null);
                    } else if (value instanceof Collection<?> collection) {
                        collection.forEach(SensitiveFieldMasker::maskObject);
                    }
                } catch (Exception ignored) {
                    // 导出脱敏尽力而为；失败不阻断导出
                }
            }
            clazz = clazz.getSuperclass();
        }
    }
}
