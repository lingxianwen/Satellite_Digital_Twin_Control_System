package org.example.satellite.service;



import com.baomidou.mybatisplus.core.metadata.IPage;
import org.example.satellite.dto.TelecommandCreateRequest;
import org.example.satellite.dto.TelecommandGroupRequest;
import org.example.satellite.dto.TelecommandGroupResponse;
import org.example.satellite.dto.TelecommandQueryRequest;
import org.example.satellite.dto.TelecommandSendLogQueryRequest;
import org.example.satellite.dto.TelecommandSendRequest;
import org.example.satellite.dto.TelecommandUpdateRequest;
import org.example.satellite.entity.TelecommandConfig;
import org.example.satellite.entity.TelecommandSendLog;
import org.springframework.web.multipart.MultipartFile;


import java.util.List;
import java.util.Map;

public interface TelecommandService {

    IPage<TelecommandConfig> pageCommands(TelecommandQueryRequest request);

    TelecommandConfig getCommand(Long id);

    Long createCommand(TelecommandCreateRequest request);

    Boolean updateCommand(TelecommandUpdateRequest request);

    Boolean deleteCommand(Long id);

    Boolean disableCommand(Long id);

    Map<String, Object> sendCommand(TelecommandSendRequest request);

    IPage<TelecommandSendLog> pageSendLogs(TelecommandSendLogQueryRequest request);

    Map<String, Object> importCommandExcel(MultipartFile file, String satelliteName);
    List<TelecommandConfig> importGroupExcel(MultipartFile file, String satelliteName);

    List<TelecommandGroupResponse> listCommandGroups();

    TelecommandGroupResponse getCommandGroup(Long id);

    Long saveCommandGroup(TelecommandGroupRequest request);

    Boolean deleteCommandGroup(Long id);
}
