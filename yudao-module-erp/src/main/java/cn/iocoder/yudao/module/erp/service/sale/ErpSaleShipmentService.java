package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentCreateReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentNodeCreateReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentSignReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleVmiStatsRespVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentNodeDO;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * ERP 销售发运单 Service 接口（平台定制，规格书第⑨项）
 *
 * 三单分工：发货通知单管仓内指令、销售出库单管库存与应收、发运单管运输与签收；
 * 发运单不记库存账、不记应收账
 *
 * @author 智慧管理平台
 */
public interface ErpSaleShipmentService {

    // ==================== 查询 ====================

    /**
     * 获得发运单
     *
     * @param id 编号
     * @return 发运单
     */
    ErpSaleShipmentDO getSaleShipment(Long id);

    /**
     * 获得发运单分页
     *
     * @param pageReqVO 分页查询
     * @return 发运单分页
     */
    PageResult<ErpSaleShipmentDO> getSaleShipmentPage(ErpSaleShipmentPageReqVO pageReqVO);

    /**
     * 获得发运明细列表
     *
     * @param shipmentId 发运单编号
     * @return 明细列表
     */
    List<ErpSaleShipmentItemDO> getShipmentItemListByShipmentId(Long shipmentId);

    /**
     * 获得运输节点时间线（occur_time、id 正序）
     *
     * @param shipmentId 发运单编号
     * @return 节点列表
     */
    List<ErpSaleShipmentNodeDO> getShipmentTimeline(Long shipmentId);

    /**
     * 待补录运单号清单（方式2、status∈{1,2}、运单号为空）
     *
     * @return 发运单列表
     */
    List<ErpSaleShipmentDO> getWaybillPendingList();

    // ==================== 建单 ====================

    /**
     * 创建发运单（一出库单可拆多张发运单，按 out_item_id 聚合未取消数量守恒，超量整单拒绝）
     *
     * @param createReqVO 创建信息
     * @return 编号
     */
    Long createSaleShipment(ErpSaleShipmentCreateReqVO createReqVO);

    // ==================== 状态动作 ====================

    /**
     * 装车（status 0→1，写 load_time）；自提单（方式4）同一动作内直接全量签收，status 直达 3
     *
     * @param id 编号
     */
    void updateLoad(Long id);

    /**
     * 发运（status 1→2，写 ship_time）；方式2 校验承运商必填、运单号可空待补；
     * 发运后按 erpOutNo 单向回填 MesWmProductSalesDO 的 carrier/shippingNumber（失败只记日志不回滚）
     *
     * @param id 编号
     */
    void updateShip(Long id);

    /**
     * 签收（逐行登记 signed/rejected，校验 signed+rejected≤count；点完成时每行必须=count，
     * 差额强制归类 rejected 并在行 remark 写明少货/拒收原因；单头定 sign_result、status→3；
     * 随后两级聚合回写，全部同一事务）
     *
     * @param reqVO 签收登记
     */
    void signSaleShipment(ErpSaleShipmentSignReqVO reqVO);

    /**
     * 取消（仅 status 0/1 可取消，在途不可取消；取消后占用数量自动释放）
     *
     * @param id 编号
     */
    void cancelSaleShipment(Long id);

    /**
     * 补录运单号（仅方式2、status∈{1,2,3}，只改 waybill_no 一个字段，不动状态机；补录后单向回填 MES）
     *
     * @param id 编号
     * @param waybillNo 运单号
     */
    void updateWaybill(Long id, String waybillNo);

    /**
     * 人工回填拒收退货单号（仅 sign_result=3 拒收单，仅追溯，不自动生成退货单）
     *
     * @param id 编号
     * @param returnNo 退货单号
     */
    void updateReturnNo(Long id, String returnNo);

    // ==================== VMI 寄售统计（方式3，只读聚合，严禁记账） ====================

    /**
     * 寄售统计：寄售在途 = 方式3 且 status=2 的发运明细 Σ(count-signed-rejected) 按产品+中转仓；
     * 寄售库存 = 方式3 已签收明细 Σ signed_count 按产品+中转仓。只读查询，不走调拨单
     *
     * @return 统计列表
     */
    List<ErpSaleVmiStatsRespVO> getVmiStats();

    // ==================== 节点服务回调（ErpSaleShipmentNodeService 联动用） ====================

    /**
     * 签收类节点（4/5/6）联动签收登记（同一事务，含两级回写）
     */
    Long signForNode(ErpSaleShipmentNodeCreateReqVO reqVO);

    /**
     * 已装车节点驱动 0→1（自提联动全量签收）
     */
    Long loadForNode(ErpSaleShipmentNodeCreateReqVO reqVO);

    /**
     * 已发运节点驱动 1→2（含 MES 回填事件）
     */
    Long shipForNode(ErpSaleShipmentNodeCreateReqVO reqVO);

    /**
     * 校验发运单存在（节点服务用）
     */
    ErpSaleShipmentDO lockShipmentForNode(Long id);

    /**
     * 回写头当前节点/时间（节点服务登记"只落节点"类节点后调用）
     */
    void updateCurrentNode(Long shipmentId, int nodeStatus, java.time.LocalDateTime occurTime);

}
