package cn.iocoder.yudao.module.erp.dal.dataobject.sale;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

/**
 * 销售订单批量导入任务 DO（阶段二第 4 部分）。
 *
 * <p>状态机：{@code TODO → PROCESSING → DONE | PARTIAL_FAILED | FAILED}。
 * 幂等：{@code (tenant_id, file_hash, operator_id)} 唯一——同一个人重复上传同一文件只会有一个任务。
 *
 * @author 智慧管理平台
 */
@TableName("erp_sale_order_import_task")
@KeySequence("erp_sale_order_import_task_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ErpSaleOrderImportTaskDO extends BaseDO {

    public static final String STATUS_TODO = "TODO";
    public static final String STATUS_PROCESSING = "PROCESSING";
    public static final String STATUS_DONE = "DONE";
    public static final String STATUS_PARTIAL_FAILED = "PARTIAL_FAILED";
    public static final String STATUS_FAILED = "FAILED";

    @TableId
    private Long id;

    private String fileName;

    /** 文件 SHA-256，幂等键 */
    private String fileHash;

    /** 操作人（system_users.id），幂等键 */
    private Long operatorId;

    private String status;

    private Integer totalRows;

    private Integer successRows;

    private Integer failedRows;

    /** 整体失败原因（文件级） */
    private String errorMsg;

}