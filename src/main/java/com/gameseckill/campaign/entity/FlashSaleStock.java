package com.gameseckill.campaign.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.experimental.Accessors;

import java.time.Instant;

/** @author 虎哥 */
@Data
@Accessors(chain = true)
@TableName("campaign_stock")
public class FlashSaleStock {
    @TableId(type = IdType.INPUT)
    private Long campaignId;
    private Integer stock;
    private Instant beginTime;
    private Instant endTime;
}
