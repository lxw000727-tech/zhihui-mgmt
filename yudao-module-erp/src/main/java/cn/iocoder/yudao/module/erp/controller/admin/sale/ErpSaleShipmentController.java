package cn.iocoder.yudao.module.erp.controller.admin.sale;

import cn.hutool.core.collection.CollUtil;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentCreateReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentNodeCreateReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentSignReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleVmiStatsRespVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentNodeDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpCustomerDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpWarehouseDO;
import cn.iocoder.yudao.module.erp.service.sale.ErpCustomerService;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleShipmentNodeService;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleShipmentService;
import cn.iocoder.yudao.module.erp.service.stock.ErpWarehouseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.convertSet;
import static cn.iocoder.yudao.framework.common.util.collection.MapUtils.findAndThen;

@Tag(name = "管理后台 - ERP 销售发运单（平台定制）")
@RestController
@RequestMapping("/erp/sale-shipment")
@Validated
public class ErpSaleShipmentController {

    @Resource
    private ErpSaleShipmentService shipmentService;
    @Resource
    private ErpSaleShipmentNodeService shipmentNodeService;
    @Resource
    private ErpCustomerService customerService;
    @Resource
    private ErpWarehouseService warehouseService;

    @PostMapping("/create")
    @Operation(summary = "创建发运单（一出库单可拆多张，数量守恒超量整单拒绝）")
    @PreAuthorize("@ss.hasPermission('erp:sale-shipment:create')")
    public CommonResult<Long> createSaleShipment(@Valid @RequestBody ErpSaleShipmentCreateReqVO createReqVO) {
        return success(shipmentService.createSaleShipment(createReqVO));
    }

    @PutMapping("/load")
    @Operation(summary = "装车（自提单装车即全量签收，不经历在途）")
    @Parameter(name = "id", description = "编号", required = true)
    @PreAuthorize("@ss.hasPermission('erp:sale-shipment:load')")
    public CommonResult<Boolean> updateLoad(@RequestParam("id") Long id) {
        shipmentService.updateLoad(id);
        return success(true);
    }

    @PutMapping("/ship")
    @Operation(summary = "发运（方式2运单号可空后补；发运后单向回填 MES 承运信息）")
    @Parameter(name = "id", description = "编号", required = true)
    @PreAuthorize("@ss.hasPermission('erp:sale-shipment:ship')")
    public CommonResult<Boolean> updateShip(@RequestParam("id") Long id) {
        shipmentService.updateShip(id);
        return success(true);
    }

    @PutMapping("/sign")
    @Operation(summary = "签收登记（逐行登记 signed/rejected；点完成差额强制归类，两级聚合回写）")
    @PreAuthorize("@ss.hasPermission('erp:sale-shipment:sign')")
    public CommonResult<Boolean> signSaleShipment(@Valid @RequestBody ErpSaleShipmentSignReqVO signReqVO) {
        shipmentService.signSaleShipment(signReqVO);
        return success(true);
    }

    @PutMapping("/cancel")
    @Operation(summary = "取消发运单（仅待装车/已装车可取消）")
    @Parameter(name = "id", description = "编号", required = true)
    @PreAuthorize("@ss.hasPermission('erp:sale-shipment:cancel')")
    public CommonResult<Boolean> cancelSaleShipment(@RequestParam("id") Long id) {
        shipmentService.cancelSaleShipment(id);
        return success(true);
    }

    @PutMapping("/update-waybill")
    @Operation(summary = "补录运单号（仅方式2、status∈{1,2,3}，不动状态机；补录后单向回填 MES）")
    @Parameter(name = "id", description = "编号", required = true)
    @Parameter(name = "waybillNo", description = "运单号", required = true)
    @PreAuthorize("@ss.hasPermission('erp:sale-shipment:update')")
    public CommonResult<Boolean> updateWaybill(@RequestParam("id") Long id,
                                               @RequestParam("waybillNo") String waybillNo) {
        shipmentService.updateWaybill(id, waybillNo);
        return success(true);
    }

    @PutMapping("/update-return-no")
    @Operation(summary = "人工回填拒收退货单号（仅拒收单，仅追溯）")
    @Parameter(name = "id", description = "编号", required = true)
    @Parameter(name = "returnNo", description = "退货单号", required = true)
    @PreAuthorize("@ss.hasPermission('erp:sale-shipment:update')")
    public CommonResult<Boolean> updateReturnNo(@RequestParam("id") Long id,
                                                @RequestParam("returnNo") String returnNo) {
        shipmentService.updateReturnNo(id, returnNo);
        return success(true);
    }

    @GetMapping("/waybill-pending")
    @Operation(summary = "待补录运单号清单（方式2、status∈{1,2}、运单号为空）")
    @PreAuthorize("@ss.hasPermission('erp:sale-shipment:query')")
    public CommonResult<List<ErpSaleShipmentRespVO>> getWaybillPendingList() {
        return success(buildShipmentRespVOList(shipmentService.getWaybillPendingList()));
    }

    @PutMapping("/add-node")
    @Operation(summary = "登记运输节点（9.9：只许前进；签收类节点联动签收逻辑同一事务）")
    @PreAuthorize("@ss.hasPermission('erp:sale-shipment:node')")
    public CommonResult<Long> addShipmentNode(@Valid @RequestBody ErpSaleShipmentNodeCreateReqVO reqVO) {
        return success(shipmentNodeService.registerNode(reqVO));
    }

    @GetMapping("/timeline")
    @Operation(summary = "获得发运单节点时间线（occur_time、id 正序）")
    @Parameter(name = "id", description = "发运单编号", required = true)
    @PreAuthorize("@ss.hasPermission('erp:sale-shipment:query')")
    public CommonResult<List<ErpSaleShipmentNodeDO>> getShipmentTimeline(@RequestParam("id") Long id) {
        return success(shipmentService.getShipmentTimeline(id));
    }

    @GetMapping("/vmi-stats")
    @Operation(summary = "寄售（VMI）统计", description = "寄售在途/寄售库存按产品+中转仓聚合，只读查询，不参与任何记账")
    @PreAuthorize("@ss.hasPermission('erp:sale-shipment:query')")
    public CommonResult<List<ErpSaleVmiStatsRespVO>> getVmiStats() {
        return success(shipmentService.getVmiStats());
    }

    @GetMapping("/get")
    @Operation(summary = "获得发运单详情（含明细）")
    @Parameter(name = "id", description = "编号", required = true)
    @PreAuthorize("@ss.hasPermission('erp:sale-shipment:query')")
    public CommonResult<ErpSaleShipmentRespVO> getSaleShipment(@RequestParam("id") Long id) {
        ErpSaleShipmentDO shipment = shipmentService.getSaleShipment(id);
        if (shipment == null) {
            return success(null);
        }
        ErpSaleShipmentRespVO respVO = buildShipmentRespVOList(List.of(shipment)).get(0);
        respVO.setItems(shipmentService.getShipmentItemListByShipmentId(id));
        return success(respVO);
    }

    @GetMapping("/page")
    @Operation(summary = "获得发运单分页")
    @PreAuthorize("@ss.hasPermission('erp:sale-shipment:query')")
    public CommonResult<PageResult<ErpSaleShipmentRespVO>> getSaleShipmentPage(@Valid ErpSaleShipmentPageReqVO pageReqVO) {
        PageResult<ErpSaleShipmentDO> pageResult = shipmentService.getSaleShipmentPage(pageReqVO);
        return success(new PageResult<>(buildShipmentRespVOList(pageResult.getList()), pageResult.getTotal()));
    }

    // ==================== 拼接 VO ====================

    private List<ErpSaleShipmentRespVO> buildShipmentRespVOList(List<ErpSaleShipmentDO> list) {
        if (CollUtil.isEmpty(list)) {
            return List.of();
        }
        List<ErpSaleShipmentRespVO> voList = BeanUtils.toBean(list, ErpSaleShipmentRespVO.class);
        // 客户名称（空集合防御：避免 IN () SQL 语法错误）
        java.util.Set<Long> customerIds = convertSet(list, ErpSaleShipmentDO::getCustomerId);
        Map<Long, ErpCustomerDO> customerMap = customerIds.isEmpty() ? Map.of()
                : customerService.getCustomerMap(customerIds);
        // 中转仓名称（方式1/2/4 的发运单 destWarehouseId 为空）
        java.util.Set<Long> warehouseIds = convertSet(list, ErpSaleShipmentDO::getDestWarehouseId);
        Map<Long, ErpWarehouseDO> warehouseMap = warehouseIds.isEmpty() ? Map.of()
                : warehouseService.getWarehouseMap(warehouseIds);
        voList.forEach(vo -> {
            findAndThen(customerMap, vo.getCustomerId(), customer -> vo.setCustomerName(customer.getName()));
            findAndThen(warehouseMap, vo.getDestWarehouseId(), warehouse -> vo.setDestWarehouseName(warehouse.getName()));
        });
        return voList;
    }

}
