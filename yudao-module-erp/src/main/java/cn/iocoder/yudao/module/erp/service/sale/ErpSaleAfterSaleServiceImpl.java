package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.aftersale.ErpSaleAfterSaleCreateReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.aftersale.ErpSaleAfterSalePageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleAfterSaleDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleAfterSaleMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.*;

@Service
public class ErpSaleAfterSaleServiceImpl implements ErpSaleAfterSaleService {

    @Resource
    private ErpSaleAfterSaleMapper afterSaleMapper;
    @Resource
    private ErpSaleOrderService saleOrderService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long create(ErpSaleAfterSaleCreateReqVO reqVO) {
        ErpSaleOrderDO order = saleOrderService.getSaleOrder(reqVO.getOrderId());
        if (order == null) {
            throw exception(AFTER_SALE_ORDER_NOT_EXISTS, reqVO.getOrderId());
        }
        ErpSaleAfterSaleDO record = ErpSaleAfterSaleDO.builder()
                .orderId(order.getId()).orderNo(order.getNo()).customerId(order.getCustomerId())
                .type(reqVO.getType()).description(reqVO.getDescription()).status(0)
                .relatedNo(reqVO.getRelatedNo()).build();
        afterSaleMapper.insert(record);
        return record.getId();
    }

    @Override
    public PageResult<ErpSaleAfterSaleDO> getPage(ErpSaleAfterSalePageReqVO reqVO) {
        return afterSaleMapper.selectPage(reqVO);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateStatus(Long id, Integer status, String result) {
        ErpSaleAfterSaleDO record = afterSaleMapper.selectById(id);
        if (record == null) {
            throw exception(AFTER_SALE_STATUS_INVALID);
        }
        Integer from;
        if (Integer.valueOf(1).equals(status) && Integer.valueOf(0).equals(record.getStatus())) {
            from = 0;
        } else if (Integer.valueOf(2).equals(status) && Integer.valueOf(1).equals(record.getStatus())) {
            from = 1;
        } else {
            throw exception(AFTER_SALE_STATUS_INVALID);
        }
        if (afterSaleMapper.updateStatus(id, from, status, result) == 0) {
            throw exception(AFTER_SALE_STATUS_INVALID);
        }
    }
}
