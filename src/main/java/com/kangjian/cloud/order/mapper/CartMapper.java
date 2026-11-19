package com.kangjian.cloud.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.order.dto.CartAddDTO;
import com.kangjian.cloud.order.entity.CartEntity;
import com.kangjian.cloud.order.vo.CartVO;
import org.springframework.stereotype.Repository;

import java.io.Serializable;
import java.util.List;

@Repository
public interface CartMapper extends BaseMapper<CartEntity> {
    public int addCart(CartEntity cartEntity);

}