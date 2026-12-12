package com.life.bank.palm.dao.rail;

import lombok.Data;

@Data
public class RailPerson {
    private Integer id;
    private String personNo;
    private String personType;
    private String name;
    private String contact;
    private String positionName;
    private String education;
    private String speciality;
    private Integer experienceYears;
    private String team;
    private String tradeName;
    private String specialOperation;
    private String certificate;
    private String entryDate;
    private String exitDate;
    private boolean hasCredentialFile;
}
