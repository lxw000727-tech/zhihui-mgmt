package cn.iocoder.yudao.module.system.framework.sensitive;

import cn.hutool.extra.spring.SpringUtil;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.BeanProperty;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.ser.ContextualSerializer;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/**
 * 敏感金额序列化器：无权角色输出 "***"，有权角色输出原值。
 */
public class SensitiveAmountSerializer extends JsonSerializer<BigDecimal> implements ContextualSerializer {

    private static final Map<SensitiveAmount.SensitiveType, Set<String>> ALLOWED = Map.of(
            SensitiveAmount.SensitiveType.SALARY,
            Set.of("super_admin", "gm", "hr_staff", "fin_manager", "fin_cashier"),
            SensitiveAmount.SensitiveType.PURCHASE_COST,
            Set.of("super_admin", "gm", "pur_manager", "pur_staff", "fin_manager", "fin_accountant", "fin_cost"),
            SensitiveAmount.SensitiveType.SALE_PRICE,
            Set.of("super_admin", "gm", "sale_manager", "sale_staff", "sale_clerk", "fin_manager",
                    "fin_accountant", "fin_cost"),
            SensitiveAmount.SensitiveType.BANK_ACCOUNT,
            Set.of("super_admin", "gm", "fin_manager", "fin_cashier"));

    private SensitiveAmount.SensitiveType type;

    public SensitiveAmountSerializer() {
    }

    public SensitiveAmountSerializer(SensitiveAmount.SensitiveType type) {
        this.type = type;
    }

    @Override
    public void serialize(BigDecimal value, JsonGenerator gen, SerializerProvider serializers) throws IOException {
        if (value == null) {
            gen.writeNull();
            return;
        }
        if (canView(type)) {
            gen.writeNumber(value);
        } else {
            gen.writeString("***");
        }
    }

    @Override
    public JsonSerializer<?> createContextual(SerializerProvider prov, BeanProperty property)
            throws JsonMappingException {
        if (property == null) {
            return this;
        }
        SensitiveAmount annotation = property.getAnnotation(SensitiveAmount.class);
        return annotation == null ? this : new SensitiveAmountSerializer(annotation.value());
    }

    public static boolean canView(SensitiveAmount.SensitiveType type) {
        try {
            Long userId = SecurityFrameworkUtils.getLoginUserId();
            if (userId == null) {
                return false;
            }
            Set<String> roles = ALLOWED.get(type);
            return roles != null && SpringUtil.getBean(PermissionApi.class)
                    .hasAnyRoles(userId, roles.toArray(new String[0]));
        } catch (Exception ex) {
            return false;
        }
    }
}
