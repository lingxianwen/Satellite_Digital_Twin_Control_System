package org.example.satellite;

import com.influxdb.client.InfluxDBClient;
import com.influxdb.client.InfluxDBClientFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("org.example.satellite.mapper")
public class SatelliteApplication {

    public static void main(String[] args) {
        SpringApplication.run(SatelliteApplication.class, args);
//        String token = System.getenv("INFLUX_TOKEN");
//        String bucket = "satitile_programe";
//        String org = "digital_twin";
//
//        InfluxDBClient client = InfluxDBClientFactory.create("http://127.0.0.1:8086", token.toCharArray());
    }

}
