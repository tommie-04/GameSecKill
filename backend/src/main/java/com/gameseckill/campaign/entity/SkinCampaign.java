package com.gameseckill.campaign.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.time.Instant;

/** @author 虎哥 */
@Data
@Accessors(chain = true)
@TableName("skin_campaign")
public class SkinCampaign implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long gameId;
    private String gameName;
    private String skinName;
    private String title;
    private String subTitle;
    private String rules;
    private Long discountValue;

    @TableField(exist = false)
    private Integer stock;
    @TableField(exist = false)
    private Instant beginTime;
    @TableField(exist = false)
    private Instant endTime;
}
