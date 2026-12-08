package com.example.navimaps;

/** Model data satu riwayat perjalanan (baris tabel "perjalanan"). */
public class Perjalanan {
    public static final String SELESAI = "selesai";
    public static final String DIBATALKAN = "dibatalkan";

    public long id;
    public String tujuan, alamat, moda, status;
    public double lat, lon;
    public double jarakRute;    // jarak rute rencana dari OSRM (m)
    public double jarakTempuh;  // jarak yang benar-benar ditempuh menurut GPS (m)
    public long durasi;         // detik
    public int langkah;         // dari sensor langkah
    public long mulai, selesai; // epoch ms
}
