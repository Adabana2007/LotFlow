package com.lotflow.service;

import com.lotflow.dto.ListingImageDTO;
import com.lotflow.dto.MediaUploadDTO;
import com.lotflow.dto.AvatarRegistrationDTO;
import com.lotflow.entity.ListingImageDO;
import com.lotflow.vo.ImageUrlVO;
import com.lotflow.vo.MediaUploadVO;

import java.io.InputStream;

/** 商品图片上传、校验和读取。 */
public interface MediaStorageService {

    MediaUploadVO createUpload(long sellerId, long listingId, MediaUploadDTO request);

    MediaUploadVO createAvatarUpload(long userId, MediaUploadDTO request);

    String validateAvatar(long userId, AvatarRegistrationDTO request);

    MediaContent openAvatar(long userId);

    void storeUpload(String ticket, String contentType, long contentLength, InputStream inputStream);

    String validateUploaded(long sellerId, long listingId, ListingImageDTO request);

    ImageUrlVO readUrl(Long viewerId, long listingId, long imageId);

    MediaContent openContent(String ticket);

    /** 读取已公开上架商品的校验图片（供列表卡片与详情页直接展示）。 */
    MediaContent openPublicListingImage(long listingId, long imageId);
}
