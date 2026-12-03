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
-- Table structure for table `erp_stock_recon_diff`
--

DROP TABLE IF EXISTS `erp_stock_recon_diff`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `erp_stock_recon_diff` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `tenant_id` bigint NOT NULL COMMENT '租户编号',
  `batch_no` varchar(32) NOT NULL COMMENT '巡检批次号',
  `check_type` varchar(32) NOT NULL COMMENT '核对类型：STOCK_COUNT/RESERVED_COUNT',
  `product_id` bigint NOT NULL COMMENT '产品编号',
  `warehouse_id` bigint NOT NULL COMMENT '仓库编号',
  `ledger_value` decimal(24,6) NOT NULL COMMENT '台账值',
  `calculated_value` decimal(24,6) NOT NULL COMMENT '流水/占用计算值',
  `diff_value` decimal(24,6) NOT NULL COMMENT '差额=台账值-计算值',
  `check_time` datetime NOT NULL COMMENT '巡检时间',
  `remark` varchar(255) DEFAULT NULL COMMENT '备注',
  `creator` varchar(64) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT NULL,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_stock_recon_batch_key` (`tenant_id`,`batch_no`,`check_type`,`product_id`,`warehouse_id`),
  KEY `idx_stock_recon_batch` (`tenant_id`,`batch_no`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='ERP 库存对账差异记录';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `erp_stock_recon_diff`
--

LOCK TABLES `erp_stock_recon_diff` WRITE;
/*!40000 ALTER TABLE `erp_stock_recon_diff` DISABLE KEYS */;
INSERT INTO `erp_stock_recon_diff` VALUES (1,1,'20261203012637781','STOCK_COUNT',7217,8010,5283.000000,5282.000000,1.000000,'2026-12-03 01:26:38','台账值 5283.0000 vs 计算值 5282.0000','9500','2026-12-03 01:26:38','9500','2026-12-03 01:26:38',_binary '\0');
/*!40000 ALTER TABLE `erp_stock_recon_diff` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-12-03 23:25:38
