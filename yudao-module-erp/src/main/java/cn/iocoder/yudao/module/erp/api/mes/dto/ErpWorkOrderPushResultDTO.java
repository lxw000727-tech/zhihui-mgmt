package cn.iocoder.yudao.module.erp.api.mes.dto;

import lombok.Data;

import java.util.List;

/**
 * ERP → MES 工单下推结果 DTO
 *
 * @author 智慧管理平台
 */
@Data
public class ErpWorkOrderPushResultDTO {

    /**
     * 生成的工单数量
     */
    private Integer createdCount;
    /**
     * 跳过的行数（剩余量已为 0）
     */
    private Integer skippedCount;
    /**
     * 生成的工单号列表
     */
    private List<String> workOrderCodes;

}
