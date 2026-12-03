-- MySQL dump 10.13  Distrib 8.4.5, for Win64 (x86_64)
--
-- Host: 127.0.0.1    Database: ruoyi-vue-pro
-- ------------------------------------------------------
-- Server version	8.4.5

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;

--
-- Table structure for table `erp_sale_refund`
--

DROP TABLE IF EXISTS `erp_sale_refund`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `erp_sale_refund` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `no` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '退款单号',
  `return_id` bigint NOT NULL COMMENT '销售退货单编号（关联 erp_sale_return.id）',
  `return_no` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '销售退货单号（冗余）',
  `order_id` bigint DEFAULT NULL COMMENT '销售订单编号（冗余，关联 erp_sale_order.id）',
  `order_no` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '销售订单号（冗余）',
  `customer_id` bigint NOT NULL COMMENT '客户编号（关联 erp_customer.id）',
  `account_id` bigint DEFAULT NULL COMMENT '结算账户编号（退款账户）',
  `refund_price` decimal(18,4) NOT NULL COMMENT '退款金额，单位：元（正数）',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '退款状态：0待退款、1成功、2失败可重试、3取消',
  `fail_reason` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '失败原因（status=2 时记录）',
  `receipt_id` bigint DEFAULT NULL COMMENT '冲抵收款单编号（关联 erp_finance_receipt.id，成功后回填）',
  `refund_time` datetime DEFAULT NULL COMMENT '退款成功时间',
  `invoice_red_flag` tinyint NOT NULL DEFAULT '0' COMMENT '红冲标记：0无需红冲、1待红冲、2已红冲（本期只置标记，不生成红字发票）',
  `remark` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `creator` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL DEFAULT '0' COMMENT '租户编号',
  PRIMARY KEY (`id`),
  KEY `idx_no` (`no`),
  KEY `idx_return_id` (`return_id`),
  KEY `idx_customer_id` (`customer_id`),
  KEY `idx_tenant_id` (`tenant_id`)
) ENGINE=InnoDB AUTO_INCREMENT=10 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='ERP 售后退款单';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `erp_sale_refund`
--

LOCK TABLES `erp_sale_refund` WRITE;
/*!40000 ALTER TABLE `erp_sale_refund` DISABLE KEYS */;
INSERT INTO `erp_sale_refund` VALUES (3,'TKD20261130000001',15025,'XSTH20261130000001',15051,'XSDD20261130000001',6051,9005,620.0000,1,NULL,17033,'2026-11-30 02:39:01',0,'DEMO-黄金链-售后退款','9007','2026-11-30 02:39:01','9007','2026-11-30 02:39:01',_binary '\0',100),(4,'TKD20261130000002',15026,'XSTH20261130000002',15054,'XSDD20261130000004',6056,9007,620.0000,1,NULL,17034,'2026-11-30 16:08:52',0,'DEMO-黄金链-售后退款','9527','2026-11-30 16:08:52','9526','2026-11-30 16:08:52',_binary '\0',1),(5,'TKD20261201000001',15027,'XSTH20261201000001',15057,'XSDD20261201000002',6056,9007,300.0000,1,NULL,17036,'2026-12-01 12:25:00',0,'D-L75 全链测试','9500','2026-12-01 12:25:00','9500','2026-12-01 12:25:00',_binary '\0',1),(6,'TKD20261202000001',15028,'XSTH20261202000001',15060,'XSDD20261202000003',6056,9007,33.9000,1,NULL,17038,'2026-12-02 01:05:13',0,'TEST-OVERNIGHT-20261202','9500','2026-12-02 01:05:13','9500','2026-12-02 01:05:13',_binary '\0',1),(7,'TKD20261202000002',15029,'XSTH20261202000002',15060,'XSDD20261202000003',6056,9007,10.0000,1,NULL,17039,'2026-12-02 01:07:54',2,'TEST-OVERNIGHT-20261202 人工确认支线','9500','2026-12-02 01:07:54','9500','2026-12-02 01:17:27',_binary '\0',1),(8,'TKD20261202000003',15034,'XSTH20261202000009',15060,'XSDD20261202000003',6056,9007,1.0000,1,NULL,17040,'2026-12-02 16:05:45',0,'TEST-RETURNLOCK-CHAIN','9500','2026-12-02 16:05:45','9500','2026-12-02 16:05:45',_binary '\0',1),(9,'TKD20261202000004',15036,'XSTH20261202000011',15089,'XSDD20261202000035',6056,9007,100.0000,1,NULL,17042,'2026-12-02 19:25:30',0,'TEST-MFIX refund','9500','2026-12-02 19:25:29','9500','2026-12-02 19:25:30',_binary '\0',1);
/*!40000 ALTER TABLE `erp_sale_refund` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-12-04  1:46:07
