package cn.iocoder.yudao.module.erp.controller.admin.raw.vo.order;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

@Schema(description = "管理后台 - ERP 原始订单版本差异 Response VO")
@Data
public class ErpRawOrderVersionDiffRespVO {

    private Long oldId;
    private Long newId;
    private Integer oldVersion;
    private Integer newVersion;
    private List<Change> changes;

    @Data
    public static class Change {
        /** HEADER / ITEM_ADD / ITEM_REMOVE / ITEM_CHANGE */
        private String type;
        private Integer lineNo;
        private String customerItemCode;
        private String field;
        private String oldValue;
        private String newValue;
        /** 来源：版本快照（接收） */
        private String source;
    }

}