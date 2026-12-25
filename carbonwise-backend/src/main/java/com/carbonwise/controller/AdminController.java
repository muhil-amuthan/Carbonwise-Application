package com.carbonwise.controller;

import com.carbonwise.dto.UserDTO;
import com.carbonwise.entity.City;
import com.carbonwise.entity.Sensor;
import com.carbonwise.mapper.UserMapper;
import com.carbonwise.repository.CityRepository;
import com.carbonwise.repository.SensorRepository;
import com.carbonwise.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final UserRepository userRepository;
    private final CityRepository cityRepository;
    private final SensorRepository sensorRepository;
    private final UserMapper userMapper;

    @GetMapping("/users")
    public ResponseEntity<List<UserDTO>> getUsers() {
        List<UserDTO> users = userRepository.findAll().stream()
            .map(userMapper::toDTO)
            .collect(Collectors.toList());
        return ResponseEntity.ok(users);
    }

    @GetMapping("/cities")
    public ResponseEntity<List<City>> getCities() {
        return ResponseEntity.ok(cityRepository.findAll());
    }

    @GetMapping("/sensors")
    public ResponseEntity<List<Sensor>> getSensors() {
        return ResponseEntity.ok(sensorRepository.findAll());
    }
}
