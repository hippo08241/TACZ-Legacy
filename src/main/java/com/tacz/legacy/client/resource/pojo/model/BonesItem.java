package com.tacz.legacy.client.resource.pojo.model;

import com.google.gson.annotations.SerializedName;

import javax.annotation.Nullable;
import java.util.List;

public class BonesItem {
    @SerializedName("cubes")
    private List<CubesItem> cubes;

    @SerializedName("name")
    private String name;

    @SerializedName("pivot")
    private List<Float> pivot;

    @SerializedName("rotation")
    private List<Float> rotation;

    @SerializedName("parent")
    private String parent;

    @SerializedName("mirror")
    private boolean mirror = false;

    /** 模型建好以后还要用到骨骼的位置，但不再需要方块；方块占模型文件的绝大部分 */
    public BonesItem withoutCubes() {
        BonesItem copy = new BonesItem();
        copy.name = name;
        copy.pivot = pivot;
        copy.rotation = rotation;
        copy.parent = parent;
        copy.mirror = mirror;
        return copy;
    }

    @Nullable
    public List<CubesItem> getCubes() {
        return cubes;
    }

    public String getName() {
        return name;
    }

    public List<Float> getPivot() {
        return pivot;
    }

    public List<Float> getRotation() {
        return rotation;
    }

    public String getParent() {
        return parent;
    }

    public boolean isMirror() {
        return mirror;
    }
}
