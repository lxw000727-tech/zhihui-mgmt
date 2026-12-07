package cn.iocoder.yudao.module.mes.service.wm.productsales;

import cn.hutool.core.util.ObjUtil;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.mes.controller.admin.wm.productsales.vo.detail.MesWmProductSalesDetailSaveReqVO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.productsales.MesWmProductSalesDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.productsales.MesWmProductSalesDetailDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.productsales.MesWmProductSalesLineDO;
import cn.iocoder.yudao.module.mes.dal.mysql.wm.productsales.MesWmProductSalesDetailMapper;
import cn.iocoder.yudao.module.mes.dal.mysql.wm.productsales.MesWmProductSalesMapper;
import cn.iocoder.yudao.module.mes.enums.wm.MesWmProductSalesStatusEnum;
import cn.iocoder.yudao.module.mes.service.md.item.MesMdItemService;
import cn.iocoder.yudao.module.mes.service.wm.materialstock.MesWmMaterialStockService;
import cn.iocoder.yudao.module.mes.service.wm.warehouse.MesWmWarehouseAreaService;
import jakarta.annotation.Resource;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.util.List;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.getSumValue;
import static cn.iocoder.yudao.module.mes.enums.ErrorCodeConstants.*;

/**
 * MES 销售出库明细 Service 实现类
 *
 * @author 智慧管理平台
 */
@Service
@Validated
public class MesWmProductSalesDetailServiceImpl implements MesWmProductSalesDetailService {

    @Resource
    private MesWmProductSalesDetailMapper productSalesDetailMapper;
    @Resource
    private MesWmProductSalesMapper productSalesMapper;

    @Resource
    private MesMdItemService itemService;
    @Resource
    @Lazy
    private MesWmProductSalesLineService productSalesLineService;
    @Resource
    private MesWmMaterialStockService materialStockService;
    @Resource
    private MesWmWarehouseAreaService warehouseAreaService;

    @Override
    public Long createProductSalesDetail(MesWmProductSalesDetailSaveReqVO createReqVO) {
        // 校验数据
        validateProductSalesDetailSaveData(createReqVO);

        // 插入
        MesWmProductSalesDetailDO detail = BeanUtils.toBean(createReqVO, MesWmProductSalesDetailDO.class);
        productSalesDetailMapper.insert(detail);
        // 预占库存：拣货明细创建即锁定所选库存行（可用量不足在拣货时立即报错）
        materialStockService.updateStockReserved(createReqVO.getMaterialStockId(), createReqVO.getQuantity());
        return detail.getId();
    }

    @Override
    public void updateProductSalesDetail(MesWmProductSalesDetailSaveReqVO updateReqVO) {
        // 校验存在
        validateProductSalesDetailExists(updateReqVO.getId());
        // 校验数据
        validateProductSalesDetailSaveData(updateReqVO);

        // 预占调整：释放旧明细锁定，按新明细重新锁定（同一事务，失败整体回滚）
        MesWmProductSalesDetailDO oldDetail = validateProductSalesDetailExists(updateReqVO.getId());
        materialStockService.updateStockReserved(oldDetail.getMaterialStockId(), oldDetail.getQuantity().negate());
        materialStockService.updateStockReserved(updateReqVO.getMaterialStockId(), updateReqVO.getQuantity());

        // 更新
        MesWmProductSalesDetailDO updateObj = BeanUtils.toBean(updateReqVO, MesWmProductSalesDetailDO.class);
        productSalesDetailMapper.updateById(updateObj);
    }

    @Override
    public void deleteProductSalesDetail(Long id) {
        // 校验存在
        MesWmProductSalesDetailDO detail = validateProductSalesDetailExists(id);
        // 释放预占
        materialStockService.updateStockReserved(detail.getMaterialStockId(), detail.getQuantity().negate());
        // 删除
        productSalesDetailMapper.deleteById(id);
    }

    @Override
    public MesWmProductSalesDetailDO getProductSalesDetail(Long id) {
        return productSalesDetailMapper.selectById(id);
    }

    @Override
    public List<MesWmProductSalesDetailDO> getProductSalesDetailListBySalesId(Long salesId) {
        return productSalesDetailMapper.selectListBySalesId(salesId);
    }

    @Override
    public List<MesWmProductSalesDetailDO> getProductSalesDetailListByLineId(Long lineId) {
        return productSalesDetailMapper.selectListByLineId(lineId);
    }

    @Override
    public void deleteProductSalesDetailByLineId(Long lineId) {
        releaseReserved(productSalesDetailMapper.selectListByLineId(lineId));
        productSalesDetailMapper.deleteByLineId(lineId);
    }

    @Override
    public void deleteProductSalesDetailBySalesId(Long salesId) {
        releaseReserved(productSalesDetailMapper.selectListBySalesId(salesId));
        productSalesDetailMapper.deleteBySalesId(salesId);
    }

    /**
     * 释放一批明细的库存预占
     */
    public void releaseReserved(List<MesWmProductSalesDetailDO> details) {
        for (MesWmProductSalesDetailDO detail : details) {
            if (detail.getMaterialStockId() == null || detail.getQuantity() == null) {
                continue;
            }
            materialStockService.updateStockReserved(detail.getMaterialStockId(), detail.getQuantity().negate());
        }
    }

    private MesWmProductSalesDetailDO validateProductSalesDetailExists(Long id) {
        MesWmProductSalesDetailDO detail = productSalesDetailMapper.selectById(id);
        if (detail == null) {
            throw exception(WM_PRODUCT_SALES_DETAIL_NOT_EXISTS);
        }
        return detail;
    }

    private void validateProductSalesDetailSaveData(MesWmProductSalesDetailSaveReqVO reqVO) {
        // 校验父数据（行）存在
        MesWmProductSalesLineDO line = productSalesLineService.getProductSalesLine(reqVO.getLineId());
        if (line == null) {
            throw exception(WM_PRODUCT_SALES_LINE_NOT_EXISTS);
        }
        if (ObjUtil.notEqual(line.getSalesId(), reqVO.getSalesId())) {
            throw exception(WM_PRODUCT_SALES_DETAIL_LINE_NOT_MATCH);
        }
        // L167：父单须处于可编辑/可拣货状态（草稿或待拣货）
        MesWmProductSalesDO sales = productSalesMapper.selectById(line.getSalesId());
        if (sales == null) {
            throw exception(WM_PRODUCT_SALES_NOT_EXISTS);
        }
        if (ObjUtil.notEqual(MesWmProductSalesStatusEnum.PREPARE.getStatus(), sales.getStatus())
                && ObjUtil.notEqual(MesWmProductSalesStatusEnum.APPROVING.getStatus(), sales.getStatus())) {
            throw exception(WM_PRODUCT_SALES_STATUS_NOT_EDITABLE);
        }
        // L167：同行明细合计（排除自身）不得超过行数量
        List<MesWmProductSalesDetailDO> existingDetails = productSalesDetailMapper.selectListByLineId(reqVO.getLineId());
        BigDecimal existingTotal = getSumValue(existingDetails,
                detail -> reqVO.getId() != null && reqVO.getId().equals(detail.getId())
                        ? BigDecimal.ZERO : detail.getQuantity(),
                BigDecimal::add, BigDecimal.ZERO);
        BigDecimal newQuantity = reqVO.getQuantity() != null ? reqVO.getQuantity() : BigDecimal.ZERO;
        BigDecimal lineQuantity = line.getQuantity() != null ? line.getQuantity() : BigDecimal.ZERO;
        if (existingTotal.add(newQuantity).compareTo(lineQuantity) > 0) {
            throw exception(WM_PRODUCT_SALES_DETAIL_QUANTITY_EXCEED,
                    existingTotal.add(newQuantity), lineQuantity);
        }
        // 校验物料存在
        itemService.validateItemExistsAndEnable(reqVO.getItemId());
        if (ObjUtil.notEqual(line.getItemId(), reqVO.getItemId())) {
            throw exception(WM_PRODUCT_SALES_DETAIL_ITEM_MISMATCH);
        }
        // 校验库位存在
        warehouseAreaService.validateWarehouseAreaExists(
                reqVO.getWarehouseId(), reqVO.getLocationId(), reqVO.getAreaId());
        // 校验库存记录存在且物料一致
        materialStockService.validateSelectedStock(
                reqVO.getMaterialStockId(), reqVO.getItemId(), reqVO.getBatchId(), reqVO.getBatchCode(),
                reqVO.getWarehouseId(), reqVO.getLocationId(), reqVO.getAreaId(), reqVO.getQuantity());
    }

}
