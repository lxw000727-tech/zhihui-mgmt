package cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.run;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

@Schema(description = "管理后台 - ERP MRP 运算 Request VO")
@Data
public class ErpMrpGenerateReqVO {

    @Schema(description = "指定参与的销售订单号；为空表示全部已审核未关闭订单", example = "[\"XSDD20261201000001\"]")
    private List<String> orderNos;

    @Schema(description = "备注", example = "夜间批量运算")
    private String remark;

}
