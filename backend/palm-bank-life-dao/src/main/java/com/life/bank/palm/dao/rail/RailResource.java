package com.life.bank.palm.dao.rail;

import lombok.Data;

@Data
public class RailResource {
    private Integer id;
    private String filename;
    private String mediaType;
    private String visibility;
    private int byteCount;
    private byte[] payload;
}
