package com.vgc.service.request;

import com.vgc.entity.SnackCatalogItem;
import com.vgc.repository.SnackCatalogItemRepository;
import com.vgc.service.ImageStorageService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SnackCatalogImageFillerTest {

    @Mock
    private SnackCatalogItemRepository catalogItemRepository;
    @Mock
    private SsgSnackCatalogClient client;
    @Mock
    private ImageStorageService imageStorageService;

    @InjectMocks
    private SnackCatalogImageFiller sut;

    private SnackCatalogItem item(long id, String ssgImageUrl, String storedUrl) {
        SnackCatalogItem item = new SnackCatalogItem();
        item.setId(id);
        item.setSsgImageUrl(ssgImageUrl);
        item.setImageUrl(storedUrl);
        when(catalogItemRepository.findById(id)).thenReturn(Optional.of(item));
        return item;
    }

    @Test
    void 이미지가_없는_상품만_받아서_저장한다() throws Exception {
        SnackCatalogItem a = item(1L, "https://sitem.ssgcdn.com/a/1_i1_500.jpg?x=1", null);
        SnackCatalogItem b = item(2L, "https://sitem.ssgcdn.com/b.jpg", "/uploads/already.jpg");
        when(catalogItemRepository.findIdsMissingImage()).thenReturn(List.of(1L, 2L));
        when(client.getBytes("https://sitem.ssgcdn.com/a/1_i1_500.jpg?x=1")).thenReturn(new byte[]{1});
        when(imageStorageService.uploadBytes(any(), anyString())).thenReturn("/uploads/new.jpg");

        int stored = sut.fillMissingImages();

        assertThat(stored).isEqualTo(1);
        assertThat(a.getImageUrl()).isEqualTo("/uploads/new.jpg");
        assertThat(b.getImageUrl()).isEqualTo("/uploads/already.jpg");
        verify(imageStorageService).uploadBytes(any(), org.mockito.ArgumentMatchers.eq("1_i1_500.jpg"));
        verify(catalogItemRepository, times(1)).save(any());
    }

    @Test
    void 연속_실패가_한도에_닿으면_멈춘다() throws Exception {
        List<Long> ids = new ArrayList<>();
        for (long i = 1; i <= SnackCatalogImageFiller.MAX_CONSECUTIVE_FAILURES + 5; i++) {
            ids.add(i);
            if (i <= SnackCatalogImageFiller.MAX_CONSECUTIVE_FAILURES) {
                item(i, "https://sitem.ssgcdn.com/" + i + ".jpg", null);
            }
        }
        when(catalogItemRepository.findIdsMissingImage()).thenReturn(ids);
        when(client.getBytes(anyString())).thenThrow(new IOException("SSG image HTTP 403"));

        int stored = sut.fillMissingImages();

        assertThat(stored).isZero();
        verify(client, times(SnackCatalogImageFiller.MAX_CONSECUTIVE_FAILURES)).getBytes(anyString());
        verify(catalogItemRepository, never()).save(any());
    }
}
