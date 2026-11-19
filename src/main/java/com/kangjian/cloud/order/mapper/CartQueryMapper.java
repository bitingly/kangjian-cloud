package com.kangjian.cloud.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kangjian.cloud.order.vo.CartVO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface CartQueryMapper  {
    List<CartVO> selectCartWithPackage(@Param("customerId") Long customerId);
}
