package cn.iocoder.yudao.module.system.framework.sensitive;

import com.fasterxml.jackson.annotation.JacksonAnnotationsInside;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 敏感金额字段：按当前登录用户角色在 JSON 序列化层统一脱敏。
 */
@Target({ElementType.FIELD})
@Retention(RetentionPolicy.RUNTIME)
@JacksonAnnotationsInside
@JsonSerialize(using = SensitiveAmountSerializer.class)
public @interface SensitiveAmount {

    SensitiveType value();

    enum SensitiveType {
        SALARY,
        PURCHASE_COST,
        SALE_PRICE,
        BANK_ACCOUNT
    }
}
