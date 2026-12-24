package vn.oks.catalog.adapter.in.web;

import java.util.List;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;
import vn.oks.catalog.adapter.in.web.PictureProblemDtos.PictureProblemResponse;
import vn.oks.catalog.application.PictureProblem;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
interface PictureProblemWebMapper {

    List<PictureProblemResponse> toResponses(List<PictureProblem> problems);
}
