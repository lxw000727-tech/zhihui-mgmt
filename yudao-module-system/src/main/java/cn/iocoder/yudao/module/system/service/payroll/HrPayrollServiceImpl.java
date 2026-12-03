package cn.iocoder.yudao.module.system.service.payroll;

import cn.hutool.core.collection.CollUtil;
import cn.iocoder.yudao.framework.common.enums.CommonStatusEnum;
import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.system.controller.admin.payroll.vo.HrPayrollPageRespVO;
import cn.iocoder.yudao.module.system.controller.admin.payroll.vo.HrPayrollUpdateReqVO;
import cn.iocoder.yudao.module.system.dal.dataobject.dept.DeptDO;
import cn.iocoder.yudao.module.system.dal.dataobject.payroll.HrPayrollDO;
import cn.iocoder.yudao.module.system.dal.dataobject.dept.PostDO;
import cn.iocoder.yudao.module.system.dal.dataobject.user.AdminUserDO;
import cn.iocoder.yudao.module.system.dal.mysql.dept.DeptMapper;
import cn.iocoder.yudao.module.system.dal.mysql.payroll.HrPayrollMapper;
import cn.iocoder.yudao.module.system.dal.mysql.dept.PostMapper;
import cn.iocoder.yudao.module.system.dal.mysql.user.AdminUserMapper;
import cn.iocoder.yudao.module.system.enums.payroll.HrPayrollStatusEnum;
import cn.iocoder.yudao.module.system.service.user.AdminUserService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.system.enums.ErrorCodeConstants.PAYROLL_DELETED_NOT_REVIVABLE;
import static cn.iocoder.yudao.module.system.enums.ErrorCodeConstants.PAYROLL_STATUS_CHANGED;
import static cn.iocoder.yudao.module.system.enums.ErrorCodeConstants.PAYROLL_USER_DISABLED;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;

/**
 * 员工薪酬 Service 实现
 *
 * 业务规则：人力资源部核算（考勤/绩效依据 → 工资表）→ 财务部复核 → 财务部发放。
 * 权限：薪酬数据仅人事管理员、财务管理员、总经理可见。
 */
@Service
@Validated
public class HrPayrollServiceImpl implements HrPayrollService {

    /** 职务 → [基本工资下限, 上限, 岗位津贴]（生成草稿时的默认标准） */
    private static final Map<String, double[]> SALARY_BANDS = new LinkedHashMap<>();
    static {
        SALARY_BANDS.put("总经理", new double[]{26000, 29000, 6000});
        SALARY_BANDS.put("部门经理", new double[]{15000, 17500, 3200});
        SALARY_BANDS.put("车间主任", new double[]{13500, 15500, 3000});
        SALARY_BANDS.put("班组长", new double[]{6800, 7800, 1200});
    }

    @Resource
    private HrPayrollMapper payrollMapper;
    @Resource
    private AdminUserMapper userMapper;
    @Resource
    private DeptMapper deptMapper;
    @Resource
    private PostMapper postMapper;
    @Resource
    private AdminUserService userService;

    @Override
    public PageResult<HrPayrollPageRespVO> getPayrollPage(PageParam pageParam, String month, Integer status) {
        PageResult<HrPayrollDO> pageResult = payrollMapper.selectPageByMonth(pageParam, month, null, status);
        // 补齐人员信息
        Set<Long> userIds = new HashSet<>();
        pageResult.getList().forEach(p -> userIds.add(p.getUserId()));
        Map<Long, AdminUserDO> userMap = new HashMap<>();
        Map<Long, String> deptNames = new HashMap<>();
        Map<Long, String> postNames = new HashMap<>();
        if (CollUtil.isNotEmpty(userIds)) {
            for (AdminUserDO u : userMapper.selectBatchIds(userIds)) {
                userMap.put(u.getId(), u);
                DeptDO dept = u.getDeptId() != null ? deptMapper.selectById(u.getDeptId()) : null;
                deptNames.put(u.getId(), dept != null ? dept.getName() : "");
            }
            for (PostDO post : postMapper.selectList()) {
                postNames.put(post.getId(), post.getName());
            }
        }
        List<HrPayrollPageRespVO> rows = new ArrayList<>();
        for (HrPayrollDO p : pageResult.getList()) {
            HrPayrollPageRespVO vo = new HrPayrollPageRespVO();
            vo.setId(p.getId());
            vo.setMonth(p.getMonth());
            vo.setUserId(p.getUserId());
            AdminUserDO u = userMap.get(p.getUserId());
            vo.setNickname(u != null ? u.getNickname() : String.valueOf(p.getUserId()));
            vo.setDeptName(deptNames.get(p.getUserId()));
            if (u != null && u.getPostIds() != null && !u.getPostIds().isEmpty()) {
                vo.setPostName(postNames.get(u.getPostIds().iterator().next()));
            }
            vo.setBaseSalary(p.getBaseSalary());
            vo.setPostAllowance(p.getPostAllowance());
            vo.setOvertimePay(p.getOvertimePay());
            vo.setAttendanceDeduction(p.getAttendanceDeduction());
            vo.setGrossSalary(p.getGrossSalary());
            vo.setSocialInsurance(p.getSocialInsurance());
            vo.setIncomeTax(p.getIncomeTax());
            vo.setNetSalary(p.getNetSalary());
            vo.setStatus(p.getStatus());
            vo.setPayTime(p.getPayTime());
            vo.setRemark(p.getRemark());
            rows.add(vo);
        }
        return new PageResult<>(rows, pageResult.getTotal());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void generateMonth(String month) {
        // L200：按用户 upsert；有效行幂等跳过，软删草稿行复活，已提交/已发放软删行拒绝复活
        Long tenantId = TenantContextHolder.getTenantId() != null ? TenantContextHolder.getTenantId() : 0L;
        List<AdminUserDO> users = userService.getUserListByStatus(CommonStatusEnum.ENABLE.getStatus());
        for (AdminUserDO u : users) {
            HrPayrollDO payroll = buildPayroll(month, u);
            HrPayrollDO existing = payrollMapper.selectByMonthAndUserIncludingDeleted(tenantId, month, u.getId());
            if (existing == null) {
                try {
                    payrollMapper.insert(payroll);
                } catch (org.springframework.dao.DuplicateKeyException ex) {
                    // 并发：重查分流；软删草稿复活，有效行幂等返回
                    existing = payrollMapper.selectByMonthAndUserIncludingDeleted(tenantId, month, u.getId());
                    if (existing == null) {
                        throw new ServiceException(1_030_001_001, "该月工资表已存在，请勿重复生成");
                    }
                    handleExisting(existing, payroll);
                }
                continue;
            }
            handleExisting(existing, payroll);
        }
    }

    private void handleExisting(HrPayrollDO existing, HrPayrollDO fresh) {
        if (!Boolean.TRUE.equals(existing.getDeleted())) {
            // 有效行已存在：幂等跳过，不覆盖人工已核算数据
            return;
        }
        if (!HrPayrollStatusEnum.DRAFT.getStatus().equals(existing.getStatus())) {
            throw exception(PAYROLL_DELETED_NOT_REVIVABLE,
                    existing.getUserId(), existing.getStatus());
        }
        fresh.setId(existing.getId());
        if (payrollMapper.reviveDeletedDraft(fresh) == 0) {
            throw exception(PAYROLL_DELETED_NOT_REVIVABLE,
                    existing.getUserId(), existing.getStatus());
        }
    }

    private HrPayrollDO buildPayroll(String month, AdminUserDO u) {
        double[] band = null;
        String postName = "";
        if (u.getPostIds() != null && !u.getPostIds().isEmpty()) {
            PostDO post = postMapper.selectById(u.getPostIds().iterator().next());
            postName = post != null ? post.getName() : "";
        }
        for (Map.Entry<String, double[]> entry : SALARY_BANDS.entrySet()) {
            if (postName.equals(entry.getKey())) {
                band = entry.getValue();
                break;
            }
        }
        if (band == null && postName.contains("主管")) {
            band = new double[]{8800, 10500, 1600};
        }
        if (band == null) {
            band = new double[]{4600, 6200, 800};
        }
        HrPayrollDO payroll = new HrPayrollDO();
        payroll.setMonth(month);
        payroll.setUserId(u.getId());
        payroll.setBaseSalary(BigDecimal.valueOf(band[0]));
        payroll.setPostAllowance(BigDecimal.valueOf(band[2]));
        payroll.setOvertimePay(BigDecimal.ZERO);
        payroll.setAttendanceDeduction(BigDecimal.ZERO);
        fillCalcFields(payroll);
        payroll.setStatus(HrPayrollStatusEnum.DRAFT.getStatus());
        payroll.setRemark("");
        return payroll;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updatePayroll(HrPayrollUpdateReqVO reqVO) {
        HrPayrollDO payroll = payrollMapper.selectById(reqVO.getId());
        if (payroll == null) {
            throw new ServiceException(1_030_001_002, "薪酬记录不存在");
        }
        if (!HrPayrollStatusEnum.DRAFT.getStatus().equals(payroll.getStatus())) {
            throw new ServiceException(1_030_001_003, "仅草稿状态可编辑");
        }
        HrPayrollDO updateObj = new HrPayrollDO();
        updateObj.setId(reqVO.getId());
        updateObj.setBaseSalary(reqVO.getBaseSalary());
        updateObj.setPostAllowance(reqVO.getPostAllowance());
        updateObj.setOvertimePay(reqVO.getOvertimePay());
        updateObj.setAttendanceDeduction(reqVO.getAttendanceDeduction());
        updateObj.setRemark(reqVO.getRemark());
        fillCalcFields(updateObj);
        int updated = payrollMapper.update(updateObj, new UpdateWrapper<HrPayrollDO>()
                .eq("id", reqVO.getId())
                .eq("status", HrPayrollStatusEnum.DRAFT.getStatus()));
        if (updated == 0) {
            throw exception(PAYROLL_STATUS_CHANGED);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void submitMonth(String month) {
        transitionMonth(month, HrPayrollStatusEnum.DRAFT.getStatus(), HrPayrollStatusEnum.TO_REVIEW.getStatus(),
                "存在未核算完成的草稿记录，请先编辑完成", null, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void reviewMonth(String month, boolean pass) {
        Long loginUserId = null;
        try {
            loginUserId = cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId();
        } catch (Exception ignored) {
        }
        if (pass) {
            transitionMonth(month, HrPayrollStatusEnum.TO_REVIEW.getStatus(), HrPayrollStatusEnum.TO_PAY.getStatus(),
                    null, loginUserId, LocalDateTime.now());
        } else {
            // 驳回：回草稿
            transitionMonth(month, HrPayrollStatusEnum.TO_REVIEW.getStatus(), HrPayrollStatusEnum.DRAFT.getStatus(),
                    null, null, null);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void payMonth(String month) {
        transitionMonth(month, HrPayrollStatusEnum.TO_PAY.getStatus(), HrPayrollStatusEnum.PAID.getStatus(),
                null, null, LocalDateTime.now());
    }

    @Override
    public Map<String, Long> getMonthStatusSummary(String month) {
        Map<String, Long> summary = new LinkedHashMap<>();
        for (HrPayrollStatusEnum statusEnum : HrPayrollStatusEnum.values()) {
            summary.put(statusEnum.getName(),
                    payrollMapper.selectCountByMonthAndStatus(month, statusEnum.getStatus()));
        }
        return summary;
    }

    // ========== 内部方法 ==========

    /** 将整月记录从 fromStatus 批量流转到 toStatus（整月账号校验 + 原状态条件更新） */
    private void transitionMonth(String month, Integer fromStatus, Integer toStatus,
                                 String blockMessage, Long reviewerId, LocalDateTime reviewTime) {
        // 1. 复核该月全部工资行：存在非启用账号则整月拦截
        validatePayrollUsersEnabled(month);
        // 2. 取待流转行
        List<HrPayrollDO> rows = payrollMapper.selectListByMonthAndStatus(month, fromStatus);
        if (CollUtil.isEmpty(rows)) {
            throw new ServiceException(1_030_001_004, blockMessage != null ? blockMessage : "该月没有此状态的记录");
        }
        // 3. 逐行带原状态条件更新；并发交错时 0 行立即抛错并回滚整月
        for (HrPayrollDO row : rows) {
            UpdateWrapper<HrPayrollDO> update = new UpdateWrapper<HrPayrollDO>()
                    .set("status", toStatus)
                    .eq("id", row.getId())
                    .eq("status", fromStatus);
            if (reviewerId != null) {
                update.set("reviewer_id", reviewerId);
            }
            if (reviewTime != null) {
                update.set("review_time", reviewTime);
            }
            if (HrPayrollStatusEnum.PAID.getStatus().equals(toStatus)) {
                update.set("pay_time", LocalDateTime.now());
            }
            if (payrollMapper.update(null, update) != 1) {
                throw exception(PAYROLL_STATUS_CHANGED);
            }
        }
    }

    /** 校验该月全部工资行对应账号均为启用状态；停用/不存在账号一次性列出 */
    private void validatePayrollUsersEnabled(String month) {
        List<HrPayrollDO> allRows = payrollMapper.selectListByMonthAndStatus(month, null);
        if (CollUtil.isEmpty(allRows)) {
            return;
        }
        Map<Long, AdminUserDO> userMap = userService.getUserList(
                        allRows.stream().map(HrPayrollDO::getUserId).distinct().toList())
                .stream().collect(java.util.stream.Collectors.toMap(AdminUserDO::getId, user -> user));
        List<String> disabled = allRows.stream().map(row -> {
            AdminUserDO user = userMap.get(row.getUserId());
            if (user == null) {
                return "用户" + row.getUserId() + "(不存在)";
            }
            if (!CommonStatusEnum.ENABLE.getStatus().equals(user.getStatus())) {
                return user.getNickname() + "(" + user.getId() + ")";
            }
            return null;
        }).filter(Objects::nonNull).distinct().toList();
        if (!disabled.isEmpty()) {
            throw exception(PAYROLL_USER_DISABLED, String.join("、", disabled));
        }
    }

    /** 重算 应发 = 基本 + 津贴 + 加班 - 考勤扣款；社保 = 应发×10.5%；个税简化计算；实发 = 应发 - 社保 - 个税 */
    private void fillCalcFields(HrPayrollDO payroll) {
        BigDecimal gross = payroll.getBaseSalary()
                .add(payroll.getPostAllowance())
                .add(payroll.getOvertimePay())
                .subtract(payroll.getAttendanceDeduction());
        BigDecimal social = gross.multiply(BigDecimal.valueOf(0.105)).setScale(2, RoundingMode.HALF_UP);
        BigDecimal taxable = gross.subtract(social).subtract(BigDecimal.valueOf(5000));
        BigDecimal tax = BigDecimal.ZERO;
        if (taxable.signum() > 0) {
            tax = taxable.compareTo(BigDecimal.valueOf(3000)) <= 0
                    ? taxable.multiply(BigDecimal.valueOf(0.03)).setScale(2, RoundingMode.HALF_UP)
                    : taxable.multiply(BigDecimal.valueOf(0.1)).subtract(BigDecimal.valueOf(210)).setScale(2, RoundingMode.HALF_UP);
        }
        payroll.setGrossSalary(gross);
        payroll.setSocialInsurance(social);
        payroll.setIncomeTax(tax);
        payroll.setNetSalary(gross.subtract(social).subtract(tax));
    }

}
