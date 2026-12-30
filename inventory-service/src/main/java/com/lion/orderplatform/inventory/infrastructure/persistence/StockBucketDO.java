package com.lion.orderplatform.inventory.infrastructure.persistence;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** t_stock_bucket 数据对象：复合主键 (sku_id, bucket_no)，用 TableId 标 sku_id 以便简单 CRUD。 */
@Data
@TableName("t_stock_bucket")
public class StockBucketDO {

    @TableId
    private Long skuId;

    private Integer bucketNo;
    private Integer availableStock;
}
