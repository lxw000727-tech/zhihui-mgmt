package cn.iocoder.yudao.module.erp.controller.admin.raw.vo.order;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Schema(description = "管理后台 - ERP 客户料号匹配建议 Response VO")
@Data
public class ErpRawOrderMatchSuggestionRespVO {

    private Long productId;
    private String productName;
    private String productBarCode;
    /** EXACT / NORMALIZED（归一化辅助匹配，必须人工确认） */
    private String matchType;

}