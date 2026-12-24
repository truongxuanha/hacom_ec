package vn.oks.catalog.adapter.in.web;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.oks.catalog.adapter.in.web.PictureProblemDtos.PictureProblemResponse;
import vn.oks.catalog.application.query.ListPictureProblems;

/** Which pictures are missing in our storage, why, and on which products. */
@RestController
@RequestMapping("/api/v1/admin/picture-problems")
class PictureProblemController {

    private final ListPictureProblems pictureProblems;
    private final PictureProblemWebMapper mapper;

    PictureProblemController(ListPictureProblems pictureProblems, PictureProblemWebMapper mapper) {
        this.pictureProblems = pictureProblems;
        this.mapper = mapper;
    }

    @GetMapping
    List<PictureProblemResponse> pictureProblems() {
        return mapper.toResponses(pictureProblems.execute());
    }
}
