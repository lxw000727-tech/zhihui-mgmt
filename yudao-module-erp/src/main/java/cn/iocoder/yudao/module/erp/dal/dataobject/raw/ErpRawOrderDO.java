package cn.iocoder.yudao.module.erp.dal.dataobject.raw;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

import java.time.LocalDateTime;

/**
 * ERP 原始订单主单 DO（C2：留痕 + 需求凭证，不是第二套订单系统）
 *
 * 每次接收同一客户单号生成新版本快照；原始文件不可变；状态由行汇总。
 *
 * @author 智慧管理平台
 */
@TableName("erp_raw_order")
@KeySequence("erp_raw_order_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ErpRawOrderDO extends BaseDO {

    @TableId
    private Long id;
    /** 客户单号 */
    private String customerNo;
    /** 客户编号 */
    private Long customerId;
    /** 来源渠道 */
    private String sourceChannel;
    /** 单据类型：1 要货计划 2 采购订单 */
    private Integer docType;
    /** 版本号（每次接收 +1） */
    private Integer version;
    /** 原文件附件（不可变） */
    private String fileUrl;
    /** 接收时间 */
    private LocalDateTime receivedTime;
    /** 状态：0 未转 1 部分转 2 全转 3 关闭 4 作废 */
    private Integer status;
    /** 备注 */
    private String remark;

}