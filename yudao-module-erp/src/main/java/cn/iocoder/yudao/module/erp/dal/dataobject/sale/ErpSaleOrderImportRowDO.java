package cn.iocoder.yudao.module.erp.dal.dataobject.sale;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

/**
 * 销售订单导入明细行 DO。
 *
 * <p>保存原始文本（客户名/产品名/数量/单价）与处理结果：
 * 失败行的 {@code errorCode} 与手工建单**同一套错误码**（直接透传 ServiceException）。
 *
 * @author 智慧管理平台
 */
@TableName("erp_sale_order_import_row")
@KeySequence("erp_sale_order_import_row_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ErpSaleOrderImportRowDO extends BaseDO {

    public static final String STATUS_TODO = "TODO";
    public static final String STATUS_DONE = "DONE";
    public static final String STATUS_FAILED = "FAILED";

    @TableId
    private Long id;

    private Long taskId;

    /** Excel 行号（含表头，数据从 2 开始） */
    private Integer rowNo;

    private String status;

    private String customerName;

    private String productName;

    private String quantity;

    private String price;

    private Long orderId;

    private Integer errorCode;

    private String errorMsg;

}